package org.leon.loggingmodule.storage.disk;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.leon.loggingmodule.config.AuditProperties;
import org.leon.loggingmodule.model.AiCallEvent;
import org.leon.loggingmodule.model.ApiCallEvent;
import org.leon.loggingmodule.model.AuditEvent;
import org.leon.loggingmodule.model.BizAuditEvent;
import org.leon.loggingmodule.storage.AuditMetrics;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 线程安全的本地 JSONL 磁盘写入器（设计文档 §4.2）：
 * - 按天 + 单文件上限自动滚动（audit-YYYY-MM-DD-001.jsonl）；
 * - 内置总目录容量上限与过期清理三道护栏，防止打满磁盘；
 * - 任何 I/O 异常仅累加 diskFailed 计数并输出内部日志，绝不向业务线程抛出。
 */
@Slf4j
public class DiskAuditFileWriter implements AutoCloseable {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final Pattern SEQ_PATTERN = Pattern.compile("^audit-(\\d{4}-\\d{2}-\\d{2})-(\\d{3,})\\.jsonl$");
    private static final String ARCHIVED_DIR = "archived";
    private static final String CORRUPTED_DIR = "corrupted";

    private final Path baseDir;
    private final Path archivedDir;
    private final Path corruptedDir;
    private final long maxFileSizeBytes;
    private final long maxTotalSizeBytes;
    private final int maxRetentionDays;
    private final AuditMetrics metrics;
    private final ObjectMapper objectMapper;
    private final ReentrantLock lock = new ReentrantLock();

    private LocalDate activeDate;
    private Path activeFile;
    private long activeFileBytes;
    private BufferedWriter activeWriter;

    public DiskAuditFileWriter(AuditProperties.Disk diskProps, AuditMetrics metrics) {
        this(Paths.get(diskProps.getDir()),
                Math.max(1L, diskProps.getMaxFileSizeMb()) * 1024L * 1024L,
                Math.max(1L, diskProps.getMaxTotalSizeMb()) * 1024L * 1024L,
                Math.max(1, diskProps.getMaxRetentionDays()),
                metrics);
    }

    /** 便于单元测试直接指定精确字节阈值与临时目录。 */
    DiskAuditFileWriter(Path baseDir,
                        long maxFileSizeBytes,
                        long maxTotalSizeBytes,
                        int maxRetentionDays,
                        AuditMetrics metrics) {
        this.baseDir = baseDir.toAbsolutePath().normalize();
        this.archivedDir = this.baseDir.resolve(ARCHIVED_DIR);
        this.corruptedDir = this.baseDir.resolve(CORRUPTED_DIR);
        this.maxFileSizeBytes = Math.max(64L, maxFileSizeBytes);
        this.maxTotalSizeBytes = Math.max(this.maxFileSizeBytes, maxTotalSizeBytes);
        this.maxRetentionDays = Math.max(1, maxRetentionDays);
        this.metrics = metrics;
        this.objectMapper = DiskAuditObjectMapper.get();
    }

    public boolean writeEvent(AuditEvent event) {
        if (event == null) {
            return false;
        }
        return writeEvents(List.of(event)) > 0;
    }

    /**
     * 批量追加事件到 JSONL 文件，返回实际写入条数。
     */
    public int writeEvents(List<? extends AuditEvent> events) {
        if (events == null || events.isEmpty()) {
            return 0;
        }
        lock.lock();
        int written = 0;
        try {
            ensureDirectories();
            cleanupExpiredLocked();
            enforceQuotaLocked(0L);

            LocalDate today = LocalDate.now();
            for (AuditEvent event : events) {
                if (event == null) {
                    continue;
                }
                String line = serializeEvent(event);
                byte[] lineBytes = (line + "\n").getBytes(StandardCharsets.UTF_8);

                if (needsRotateLocked(today, lineBytes.length)) {
                    closeActiveWriterLocked();
                    openNextFileLocked(today);
                }
                activeWriter.write(line);
                activeWriter.newLine();
                activeFileBytes += lineBytes.length;
                written++;
            }
            if (activeWriter != null) {
                activeWriter.flush();
            }
            if (written > 0) {
                metrics.addDiskWritten(written);
                enforceQuotaLocked(0L);
            }
            return written;
        } catch (Throwable t) {
            int failed = Math.max(1, events.size() - written);
            metrics.addDiskFailed(failed);
            log.warn("[audit-disk] 写入本地兜底文件失败（成功 {} / 失败 {}，{}）: {}",
                    written, failed, metrics.summary(), t.getMessage());
            closeActiveWriterLocked();
            return written;
        } finally {
            lock.unlock();
        }
    }

    /**
     * 封口当前活跃文件并返回所有非空待重放的 JSONL 文件（按文件名升序）。
     * 封口后新写入事件会自动滚动到下一个序号文件，避免读写并发冲突。
     */
    public List<Path> sealAndListReplayableFiles() {
        lock.lock();
        try {
            if (!Files.exists(baseDir)) {
                return List.of();
            }
            if (activeFile != null && activeFileBytes > 0) {
                closeActiveWriterLocked();
            }
            cleanupExpiredLocked();

            List<Path> result = new ArrayList<>();
            try (Stream<Path> stream = Files.list(baseDir)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".jsonl"))
                        .filter(p -> activeFile == null || !activeFile.equals(p))
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .forEach(p -> {
                            try {
                                if (Files.size(p) > 0) {
                                    result.add(p);
                                } else {
                                    Files.deleteIfExists(p);
                                }
                            } catch (IOException ignored) {
                            }
                        });
            }
            return result;
        } catch (Throwable t) {
            log.warn("[audit-disk] 扫描待重放文件失败: {}", t.getMessage());
            return List.of();
        } finally {
            lock.unlock();
        }
    }

    /**
     * 重放成功后将文件归档或删除。
     */
    public void archiveFile(Path file, boolean deleteAfterReplay) {
        lock.lock();
        try {
            if (!Files.exists(file)) {
                return;
            }
            if (deleteAfterReplay) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(archivedDir);
            Path target = archivedDir.resolve(file.getFileName());
            if (Files.exists(target)) {
                String name = file.getFileName().toString();
                String unique = name.replace(".jsonl", "-" + System.currentTimeMillis() + ".jsonl");
                target = archivedDir.resolve(unique);
            }
            Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
            enforceQuotaLocked(0L);
        } catch (Throwable t) {
            log.warn("[audit-disk] 归档/删除已重放文件失败 {}: {}", file, t.getMessage());
        } finally {
            lock.unlock();
        }
    }

    /**
     * 将无法解析的坏行隔离到 corrupted/ 目录，防止单条坏数据阻塞整个文件重放。
     */
    public void appendCorruptedLine(String rawLine, String reason) {
        lock.lock();
        try {
            Files.createDirectories(corruptedDir);
            Path target = corruptedDir.resolve("corrupted-" + DATE_FMT.format(LocalDate.now()) + ".jsonl");
            String record = objectMapper.writeValueAsString(java.util.Map.of(
                    "failedAt", LocalDateTime.now().toString(),
                    "reason", reason == null ? "parse_error" : reason,
                    "rawLine", rawLine == null ? "" : rawLine));
            Files.writeString(target, record + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Throwable t) {
            log.warn("[audit-disk] 写入 corrupted 隔离文件失败: {}", t.getMessage());
        } finally {
            lock.unlock();
        }
    }

    public Path getBaseDir() {
        return baseDir;
    }

    public Path getArchivedDir() {
        return archivedDir;
    }

    public Path getCorruptedDir() {
        return corruptedDir;
    }

    @PreDestroy
    @Override
    public void close() {
        lock.lock();
        try {
            closeActiveWriterLocked();
        } finally {
            lock.unlock();
        }
    }

    private String serializeEvent(AuditEvent event) throws IOException {
        String eventType;
        if (event instanceof ApiCallEvent) {
            eventType = DiskAuditRecord.TYPE_API;
        } else if (event instanceof AiCallEvent) {
            eventType = DiskAuditRecord.TYPE_AI;
        } else if (event instanceof BizAuditEvent) {
            eventType = DiskAuditRecord.TYPE_BIZ;
        } else {
            throw new IllegalArgumentException("Unsupported AuditEvent: " + event.getClass());
        }
        DiskAuditRecord record = new DiskAuditRecord(
                DiskAuditRecord.CURRENT_SCHEMA_VERSION,
                eventType,
                LocalDateTime.now(),
                objectMapper.valueToTree(event));
        return objectMapper.writeValueAsString(record);
    }

    private boolean needsRotateLocked(LocalDate today, int nextLineBytes) {
        if (activeWriter == null || activeFile == null || !today.equals(activeDate)) {
            return true;
        }
        return activeFileBytes > 0 && (activeFileBytes + nextLineBytes) > maxFileSizeBytes;
    }

    private void openNextFileLocked(LocalDate date) throws IOException {
        int nextSeq = nextSequenceForDateLocked(date);
        String fileName = String.format("audit-%s-%03d.jsonl", DATE_FMT.format(date), nextSeq);
        Path nextPath = baseDir.resolve(fileName);
        this.activeWriter = Files.newBufferedWriter(nextPath, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        this.activeFile = nextPath;
        this.activeDate = date;
        this.activeFileBytes = Files.exists(nextPath) ? Files.size(nextPath) : 0L;
    }

    private int nextSequenceForDateLocked(LocalDate date) throws IOException {
        String dateStr = DATE_FMT.format(date);
        int maxSeq = 0;
        for (Path dir : List.of(baseDir, archivedDir)) {
            if (!Files.exists(dir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(dir)) {
                for (Path p : stream.toList()) {
                    Matcher m = SEQ_PATTERN.matcher(p.getFileName().toString());
                    if (m.matches() && dateStr.equals(m.group(1))) {
                        int seq = Integer.parseInt(m.group(2));
                        if (seq > maxSeq) {
                            maxSeq = seq;
                        }
                    }
                }
            }
        }
        return maxSeq + 1;
    }

    private void closeActiveWriterLocked() {
        if (activeWriter != null) {
            try {
                activeWriter.flush();
                activeWriter.close();
            } catch (IOException ignored) {
            } finally {
                activeWriter = null;
                activeFile = null;
                activeDate = null;
                activeFileBytes = 0L;
            }
        }
    }

    private void ensureDirectories() throws IOException {
        Files.createDirectories(baseDir);
    }

    private void cleanupExpiredLocked() {
        Instant cutoff = Instant.now().minus(maxRetentionDays, ChronoUnit.DAYS);
        for (Path dir : List.of(archivedDir, corruptedDir, baseDir)) {
            if (!Files.exists(dir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(dir)) {
                for (Path p : stream.toList()) {
                    if (!Files.isRegularFile(p) || (activeFile != null && activeFile.equals(p))) {
                        continue;
                    }
                    try {
                        if (Files.getLastModifiedTime(p).toInstant().isBefore(cutoff)) {
                            Files.deleteIfExists(p);
                        }
                    } catch (IOException ignored) {
                    }
                }
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * 超出目录总容量配额时，优先删除最旧的 archived/ 文件，再删除最旧的非活跃兜底文件。
     */
    private void enforceQuotaLocked(long incomingBytes) {
        try {
            List<Path> archived = listRegularFilesOldestFirst(archivedDir);
            List<Path> pending = listRegularFilesOldestFirst(baseDir).stream()
                    .filter(p -> activeFile == null || !activeFile.equals(p))
                    .toList();
            long total = sumSizes(archived) + sumSizes(pending) + activeFileBytes + incomingBytes;
            if (total <= maxTotalSizeBytes) {
                return;
            }
            for (Path p : archived) {
                if (total <= maxTotalSizeBytes) {
                    return;
                }
                total -= deleteQuietly(p);
            }
            for (Path p : pending) {
                if (total <= maxTotalSizeBytes) {
                    return;
                }
                total -= deleteQuietly(p);
            }
        } catch (Throwable ignored) {
        }
    }

    private List<Path> listRegularFilesOldestFirst(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparingLong(this::lastModifiedMillis))
                    .toList();
        }
    }

    private long lastModifiedMillis(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private long sumSizes(List<Path> files) {
        long sum = 0L;
        for (Path p : files) {
            try {
                sum += Files.size(p);
            } catch (IOException ignored) {
            }
        }
        return sum;
    }

    private long deleteQuietly(Path p) {
        try {
            long size = Files.size(p);
            if (Files.deleteIfExists(p)) {
                log.warn("[audit-disk] 磁盘目录超过配额上限 {} bytes，淘汰旧文件: {}", maxTotalSizeBytes, p.getFileName());
                return size;
            }
        } catch (IOException ignored) {
        }
        return 0L;
    }
}
