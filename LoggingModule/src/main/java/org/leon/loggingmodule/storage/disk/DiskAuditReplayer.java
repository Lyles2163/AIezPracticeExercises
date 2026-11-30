package org.leon.loggingmodule.storage.disk;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.leon.loggingmodule.config.AuditProperties;
import org.leon.loggingmodule.model.AiCallEvent;
import org.leon.loggingmodule.model.ApiCallEvent;
import org.leon.loggingmodule.model.BizAuditEvent;
import org.leon.loggingmodule.storage.AuditEventSink;
import org.leon.loggingmodule.storage.AuditMetrics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 磁盘兜底文件自动重放器（设计文档 §4.3）：
 * - 低频后台扫描已封口的 JSONL 兜底文件，按 batch-size 批量回写至 {@link AuditEventSink}；
 * - 单行损坏 JSON 自动隔离至 corrupted/ 目录，不阻塞同文件其他记录；
 * - 若某批写库失败（DB 仍未恢复），将未成功行原子写回原文件并中止本轮重放，保证不丢失且不重复写入已成功批次；
 * - 整文件重放成功后自动移入 archived/（或按配置删除）。
 */
@Slf4j
public class DiskAuditReplayer {

    private final DiskAuditFileWriter fileWriter;
    private final AuditEventSink sink;
    private final AuditMetrics metrics;
    private final int batchSize;
    private final boolean deleteAfterReplay;
    private final ObjectMapper objectMapper;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean replaying = new AtomicBoolean(false);

    public DiskAuditReplayer(AuditProperties properties,
                             DiskAuditFileWriter fileWriter,
                             AuditEventSink sink,
                             AuditMetrics metrics) {
        this(fileWriter, sink, metrics,
                Math.max(1, properties.getBatchSize()),
                properties.getDisk().isDeleteAfterReplay(),
                Math.max(5, properties.getDisk().getReplayIntervalSeconds()),
                true);
    }

    /** 便于单元测试显式控制是否启动定时调度器。 */
    public DiskAuditReplayer(DiskAuditFileWriter fileWriter,
                             AuditEventSink sink,
                             AuditMetrics metrics,
                             int batchSize,
                             boolean deleteAfterReplay,
                             int replayIntervalSeconds,
                             boolean startScheduler) {
        this.fileWriter = fileWriter;
        this.sink = sink;
        this.metrics = metrics;
        this.batchSize = Math.max(1, batchSize);
        this.deleteAfterReplay = deleteAfterReplay;
        this.objectMapper = DiskAuditObjectMapper.get();
        if (startScheduler) {
            this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "audit-disk-replayer");
                t.setDaemon(true);
                return t;
            });
            this.scheduler.scheduleWithFixedDelay(this::replaySafely,
                    replayIntervalSeconds, replayIntervalSeconds, TimeUnit.SECONDS);
        } else {
            this.scheduler = null;
        }
    }

    /**
     * 立即执行一轮重放，返回本次成功补录的事件总数。
     */
    public int replayNow() {
        if (!replaying.compareAndSet(false, true)) {
            return 0;
        }
        int totalReplayed = 0;
        try {
            List<Path> files = fileWriter.sealAndListReplayableFiles();
            for (Path file : files) {
                ReplayFileResult result = replaySingleFile(file);
                totalReplayed += result.replayedCount();
                if (!result.completed()) {
                    // 数据库仍不可用，中止本轮扫描，等待下一轮重试
                    break;
                }
            }
            return totalReplayed;
        } finally {
            replaying.set(false);
        }
    }

    private void replaySafely() {
        try {
            int replayed = replayNow();
            if (replayed > 0) {
                log.info("[audit-disk] 自动补录完成，本轮成功回写 {} 条 ({})", replayed, metrics.summary());
            }
        } catch (Throwable t) {
            log.warn("[audit-disk] 定时补录异常（已忽略）: {}", t.getMessage());
        }
    }

    private ReplayFileResult replaySingleFile(Path file) {
        List<String> allLines;
        try {
            allLines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("[audit-disk] 读取兜底文件失败 {}: {}", file, e.getMessage());
            return new ReplayFileResult(0, false);
        }

        int replayedInFile = 0;
        int totalLines = allLines.size();
        int idx = 0;

        while (idx < totalLines) {
            int end = Math.min(idx + batchSize, totalLines);
            List<LineEntry<ApiCallEvent>> apiBatch = new ArrayList<>();
            List<LineEntry<AiCallEvent>> aiBatch = new ArrayList<>();
            List<LineEntry<BizAuditEvent>> bizBatch = new ArrayList<>();

            for (int i = idx; i < end; i++) {
                String raw = allLines.get(i);
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                parseAndClassify(raw, apiBatch, aiBatch, bizBatch);
            }

            // 1. 回写 API 批
            if (!apiBatch.isEmpty()) {
                try {
                    sink.writeApiCalls(apiBatch.stream().map(LineEntry::event).toList());
                    metrics.addDiskReplayed(apiBatch.size());
                    replayedInFile += apiBatch.size();
                } catch (Throwable t) {
                    log.warn("[audit-disk] 补录 sys_api_call_log 失败，保留未重放记录等待下轮: {}", t.getMessage());
                    List<String> remaining = collectRemaining(apiBatch, aiBatch, bizBatch, allLines, end);
                    rewriteRemainingAtomically(file, remaining);
                    return new ReplayFileResult(replayedInFile, false);
                }
            }

            // 2. 回写 AI 批
            if (!aiBatch.isEmpty()) {
                try {
                    sink.writeAiCalls(aiBatch.stream().map(LineEntry::event).toList());
                    metrics.addDiskReplayed(aiBatch.size());
                    replayedInFile += aiBatch.size();
                } catch (Throwable t) {
                    log.warn("[audit-disk] 补录 sys_ai_call_log 失败，保留未重放记录等待下轮: {}", t.getMessage());
                    List<String> remaining = collectRemaining(List.of(), aiBatch, bizBatch, allLines, end);
                    rewriteRemainingAtomically(file, remaining);
                    return new ReplayFileResult(replayedInFile, false);
                }
            }

            // 3. 回写 BIZ 批
            if (!bizBatch.isEmpty()) {
                try {
                    sink.writeBizAudits(bizBatch.stream().map(LineEntry::event).toList());
                    metrics.addDiskReplayed(bizBatch.size());
                    replayedInFile += bizBatch.size();
                } catch (Throwable t) {
                    log.warn("[audit-disk] 补录 biz_audit 失败，保留未重放记录等待下轮: {}", t.getMessage());
                    List<String> remaining = collectRemaining(List.of(), List.of(), bizBatch, allLines, end);
                    rewriteRemainingAtomically(file, remaining);
                    return new ReplayFileResult(replayedInFile, false);
                }
            }

            idx = end;
        }

        // 整文件全部成功（或全部为空/已隔离坏行），归档或删除
        fileWriter.archiveFile(file, deleteAfterReplay);
        return new ReplayFileResult(replayedInFile, true);
    }

    private void parseAndClassify(String rawLine,
                                  List<LineEntry<ApiCallEvent>> apiBatch,
                                  List<LineEntry<AiCallEvent>> aiBatch,
                                  List<LineEntry<BizAuditEvent>> bizBatch) {
        try {
            DiskAuditRecord rec = objectMapper.readValue(rawLine, DiskAuditRecord.class);
            if (rec == null || rec.getEventType() == null || rec.getPayload() == null) {
                fileWriter.appendCorruptedLine(rawLine, "missing eventType or payload");
                return;
            }
            switch (rec.getEventType()) {
                case DiskAuditRecord.TYPE_API -> {
                    ApiCallEvent e = objectMapper.treeToValue(rec.getPayload(), ApiCallEvent.class);
                    apiBatch.add(new LineEntry<>(rawLine, e));
                }
                case DiskAuditRecord.TYPE_AI -> {
                    AiCallEvent e = objectMapper.treeToValue(rec.getPayload(), AiCallEvent.class);
                    aiBatch.add(new LineEntry<>(rawLine, e));
                }
                case DiskAuditRecord.TYPE_BIZ -> {
                    BizAuditEvent e = objectMapper.treeToValue(rec.getPayload(), BizAuditEvent.class);
                    bizBatch.add(new LineEntry<>(rawLine, e));
                }
                default -> fileWriter.appendCorruptedLine(rawLine, "unknown eventType: " + rec.getEventType());
            }
        } catch (Throwable t) {
            fileWriter.appendCorruptedLine(rawLine, t.getMessage());
        }
    }

    private List<String> collectRemaining(List<LineEntry<ApiCallEvent>> apiLeft,
                                          List<LineEntry<AiCallEvent>> aiLeft,
                                          List<LineEntry<BizAuditEvent>> bizLeft,
                                          List<String> allLines,
                                          int nextLineIndex) {
        List<String> remaining = new ArrayList<>();
        for (LineEntry<ApiCallEvent> e : apiLeft) {
            remaining.add(e.rawLine());
        }
        for (LineEntry<AiCallEvent> e : aiLeft) {
            remaining.add(e.rawLine());
        }
        for (LineEntry<BizAuditEvent> e : bizLeft) {
            remaining.add(e.rawLine());
        }
        for (int i = nextLineIndex; i < allLines.size(); i++) {
            String line = allLines.get(i);
            if (line != null && !line.isBlank()) {
                remaining.add(line);
            }
        }
        return remaining;
    }

    private void rewriteRemainingAtomically(Path file, List<String> remainingLines) {
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, remainingLines, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.warn("[audit-disk] 回写剩余未重放记录失败 {}: {}", file, e.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        if (scheduler != null) {
            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(3, TimeUnit.SECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                scheduler.shutdownNow();
            }
        }
    }

    private record LineEntry<T>(String rawLine, T event) {
    }

    private record ReplayFileResult(int replayedCount, boolean completed) {
    }
}
