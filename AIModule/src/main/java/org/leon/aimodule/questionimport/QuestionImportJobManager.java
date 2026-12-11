package org.leon.aimodule.questionimport;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.leon.aimodule.chat.service.ModelParams;
import org.leon.aimodule.chat.service.ModelResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 大文档多题 AI 识别异步分片任务管理器：
 * <ul>
 *   <li>将长文档按双约束语义切片（字符数 + 有效非空行数）</li>
 *   <li>有界并发调度逐片调用大模型，支持单片重试与 JSON 截断自动二分自愈</li>
 *   <li>支持跨分片题干去重与全局配额（0 表示全部提取，上限 2000 题）</li>
 *   <li>autoCommit=true 时通过任务级 commitLock 边抽边分批经 MCP 写入同一科目与同一导入批次</li>
 *   <li>通过 SseEmitter 推送实时进度与心跳，并支持断线重连快照回放与显式取消</li>
 * </ul>
 */
@Slf4j
@Service
public class QuestionImportJobManager {

    public static final int MAX_TOTAL_QUESTIONS = 2_000;
    public static final int PER_CHUNK_MAX_QUESTIONS = 25;
    public static final int MAX_RUNNING_JOBS_PER_USER = 2;
    private static final long SSE_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(30);
    private static final long JOB_RETENTION_MS = TimeUnit.MINUTES.toMillis(30);
    private static final long HEARTBEAT_INTERVAL_SEC = 15L;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ImportFileTextExtractor textExtractor;
    private final DocumentChunker chunker;
    private final AiQuestionImportService importService;
    private final PracticeMcpBridge mcpBridge;
    private final int concurrency;
    private final long[] retryBackoffMs;

    private final ConcurrentHashMap<String, ImportJob> jobs = new ConcurrentHashMap<>();
    private final ExecutorService coordinatorExecutor;
    private final ExecutorService chunkExecutor;
    private final ScheduledExecutorService maintenanceExecutor;

    @Autowired
    public QuestionImportJobManager(
            ImportFileTextExtractor textExtractor,
            DocumentChunker chunker,
            AiQuestionImportService importService,
            PracticeMcpBridge mcpBridge,
            @Value("${ai.question-import.concurrency:3}") int concurrency) {
        this(textExtractor, chunker, importService, mcpBridge, concurrency, new long[]{2_000L, 5_000L});
    }

    QuestionImportJobManager(
            ImportFileTextExtractor textExtractor,
            DocumentChunker chunker,
            AiQuestionImportService importService,
            PracticeMcpBridge mcpBridge,
            int concurrency,
            long[] retryBackoffMs) {
        this.textExtractor = textExtractor;
        this.chunker = chunker;
        this.importService = importService;
        this.mcpBridge = mcpBridge;
        this.concurrency = Math.max(1, Math.min(6, concurrency));
        this.retryBackoffMs = retryBackoffMs == null ? new long[]{0L, 0L} : retryBackoffMs;

        this.coordinatorExecutor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "q-import-coord");
            t.setDaemon(true);
            return t;
        });
        this.chunkExecutor = Executors.newFixedThreadPool(Math.max(4, this.concurrency * 2), r -> {
            Thread t = new Thread(r, "q-import-worker");
            t.setDaemon(true);
            return t;
        });
        this.maintenanceExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "q-import-hb");
            t.setDaemon(true);
            return t;
        });
        this.maintenanceExecutor.scheduleAtFixedRate(
                this::sendHeartbeatsAndPrune, HEARTBEAT_INTERVAL_SEC, HEARTBEAT_INTERVAL_SEC, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void shutdown() {
        maintenanceExecutor.shutdownNow();
        coordinatorExecutor.shutdownNow();
        chunkExecutor.shutdownNow();
    }

    public QuestionImportDtos.CreateJobResponse createJob(String userName,
                                                          byte[] fileBytes,
                                                          String originalFileName,
                                                          String modelKey,
                                                          Integer maxQuestions,
                                                          String instruction,
                                                          boolean autoCommit,
                                                          Long targetSubjectId,
                                                          String targetNewSubjectName) {
        String user = requireUser(userName);
        long activeCount = jobs.values().stream()
                .filter(j -> j.userName.equals(user) && j.isRunning())
                .count();
        if (activeCount >= MAX_RUNNING_JOBS_PER_USER) {
            throw new QuestionImportException("同时最多运行 " + MAX_RUNNING_JOBS_PER_USER
                    + " 个文档识别任务，请等待当前任务完成或先停止旧任务");
        }

        ImportFileTextExtractor.ExtractedText extracted = textExtractor.extractFull(fileBytes, originalFileName);
        DocumentChunker.ChunkPlan plan = chunker.chunk(extracted.text());
        if (plan.chunks().isEmpty()) {
            throw new QuestionImportException("未能从文档中切分出可识别文本内容");
        }

        ModelResolver.Resolved resolved = importService.resolveModelForImport(user, modelKey);
        ModelParams params = importService.buildImportModelParams(resolved.params());

        int normalizedMax = normalizeMaxQuestions(maxQuestions);
        Long safeSubjectId = (targetSubjectId != null && targetSubjectId > 0) ? targetSubjectId : null;
        String safeNewSubject = (targetNewSubjectName != null && !targetNewSubjectName.isBlank())
                ? targetNewSubjectName.trim() : null;

        String jobId = UUID.randomUUID().toString().replace("-", "");
        ImportJob job = new ImportJob(
                jobId,
                user,
                extracted.fileName(),
                extracted.fileType(),
                extracted.originalChars(),
                extracted.truncated() || plan.chunksTruncated(),
                params.modelKey(),
                normalizedMax,
                autoCommit,
                safeSubjectId,
                safeNewSubject,
                instruction == null ? "" : instruction.trim(),
                plan.chunks().size()
        );
        if (extracted.truncated()) {
            job.addWarning("原文档超过 " + ImportFileTextExtractor.MAX_FULL_CHARS + " 字符，已截取前段正文进行识别。");
        }
        if (plan.chunksTruncated()) {
            job.addWarning("文档分片超过单任务上限（" + DocumentChunker.DEFAULT_MAX_CHUNKS + " 片），尾部 "
                    + plan.droppedUnits() + " 个片段已跳过，建议拆分为多份文档导入。");
        }

        jobs.put(jobId, job);
        coordinatorExecutor.submit(() -> runJob(job, plan.chunks(), resolved, params));

        QuestionImportDtos.CreateJobResponse resp = new QuestionImportDtos.CreateJobResponse();
        resp.setJobId(jobId);
        resp.setFileName(job.fileName);
        resp.setFileType(job.fileType);
        resp.setOriginalChars(job.originalChars);
        resp.setTruncated(job.truncated);
        resp.setTotalChunks(job.totalChunks);
        resp.setMaxQuestions(job.maxQuestions);
        resp.setAutoCommit(job.autoCommit);
        resp.setModelUsed(job.modelUsed);
        return resp;
    }

    public SseEmitter subscribe(String userName, String jobId) {
        ImportJob job = requireOwnedJob(userName, jobId);
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emitter.onCompletion(() -> job.emitters.remove(emitter));
        emitter.onTimeout(() -> {
            job.emitters.remove(emitter);
            emitter.complete();
        });
        emitter.onError(ex -> job.emitters.remove(emitter));

        synchronized (job.emitterLock) {
            sendSingle(emitter, "started", job.toStartedPayload());
            sendSingle(emitter, "snapshot", job.toSnapshot());
            if (job.isTerminal()) {
                if ("FAILED".equals(job.status)) {
                    sendSingle(emitter, "error", Map.of("message",
                            job.errorMessage == null ? "识别任务失败" : job.errorMessage));
                } else {
                    sendSingle(emitter, "done", job.toDonePayload());
                }
                emitter.complete();
            } else {
                job.emitters.add(emitter);
            }
        }
        return emitter;
    }

    public QuestionImportDtos.JobSnapshotResponse getSnapshot(String userName, String jobId) {
        ImportJob job = requireOwnedJob(userName, jobId);
        return job.toSnapshot();
    }

    public QuestionImportDtos.CancelJobResponse cancelJob(String userName, String jobId) {
        ImportJob job = requireOwnedJob(userName, jobId);
        job.cancelled.set(true);
        return job.toCancelResponse();
    }

    private void runJob(ImportJob job,
                        List<DocumentChunker.TextChunk> chunks,
                        ModelResolver.Resolved resolved,
                        ModelParams params) {
        Semaphore permits = new Semaphore(concurrency);
        List<CompletableFuture<Void>> futures = new ArrayList<>(chunks.size());

        try {
            for (int i = 0; i < chunks.size(); i++) {
                if (job.cancelled.get() || job.quotaReached.get()) {
                    break;
                }
                permits.acquire();
                if (job.cancelled.get() || job.quotaReached.get()) {
                    permits.release();
                    break;
                }
                final DocumentChunker.TextChunk chunk = chunks.get(i);
                final int oneBasedIdx = i + 1;
                CompletableFuture<Void> f = CompletableFuture.runAsync(() -> {
                    try {
                        processOneChunk(job, chunk, oneBasedIdx, resolved, params);
                    } finally {
                        permits.release();
                    }
                }, chunkExecutor);
                futures.add(f);
            }

            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            finishJob(job);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            job.cancelled.set(true);
            finishJob(job);
        } catch (Exception e) {
            log.warn("[question-import-job] 任务异常终止: jobId={} msg={}", job.jobId, e.getMessage());
            failJob(job, e.getMessage() == null ? "分片识别任务异常中断" : e.getMessage());
        }
    }

    private void processOneChunk(ImportJob job,
                                 DocumentChunker.TextChunk chunk,
                                 int oneBasedIdx,
                                 ModelResolver.Resolved resolved,
                                 ModelParams params) {
        if (job.cancelled.get() || job.quotaReached.get()) {
            return;
        }
        int target = computeChunkTarget(job);
        if (target <= 0) {
            job.quotaReached.set(true);
            return;
        }

        try {
            AiQuestionExtractionParser.ParseOutcome outcome = extractChunkWithRetry(
                    job, resolved, params, chunk, oneBasedIdx, target);

            if (job.cancelled.get()) {
                return;
            }

            QuestionDeduplicator.DedupeResult deduped = job.deduplicator.filterNew(outcome.questions());
            List<QuestionImportDtos.ExtractedQuestion> accepted;
            String warningMsg = outcome.warnings().isEmpty()
                    ? null
                    : "分片 " + oneBasedIdx + "：" + String.join("；", outcome.warnings());

            synchronized (job.stateLock) {
                if (job.suggestedSubjectName == null
                        && outcome.suggestedSubjectName() != null
                        && !outcome.suggestedSubjectName().isBlank()) {
                    job.suggestedSubjectName = outcome.suggestedSubjectName().trim();
                }
                int limit = job.effectiveMaxQuestions();
                int remaining = Math.max(0, limit - job.questions.size());
                if (remaining <= 0) {
                    accepted = List.of();
                    job.quotaReached.set(true);
                } else if (deduped.unique().size() > remaining) {
                    accepted = new ArrayList<>(deduped.unique().subList(0, remaining));
                    job.questions.addAll(accepted);
                    job.quotaReached.set(true);
                } else {
                    accepted = new ArrayList<>(deduped.unique());
                    job.questions.addAll(accepted);
                    if (job.questions.size() >= limit) {
                        job.quotaReached.set(true);
                    }
                }
                if (warningMsg != null) {
                    job.addWarningLocked(warningMsg);
                }
            }

            String commitError = null;
            if (job.autoCommit && !accepted.isEmpty() && !job.cancelled.get()) {
                commitError = commitAcceptedChunk(job, accepted);
            }

            Map<String, Object> eventPayload;
            synchronized (job.stateLock) {
                job.completedChunks++;
                if (commitError != null) {
                    job.addWarningLocked("分片 " + oneBasedIdx + " 写入题库失败：" + commitError);
                }
                eventPayload = job.toChunkDonePayload(oneBasedIdx, accepted,
                        commitError != null ? commitError : warningMsg);
            }
            emit(job, "chunk_done", eventPayload);
        } catch (Exception e) {
            if (job.cancelled.get()) {
                return;
            }
            String err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("[question-import-job] 分片最终失败: jobId={} chunk={}/{} err={}",
                    job.jobId, oneBasedIdx, job.totalChunks, err);
            Map<String, Object> failPayload;
            synchronized (job.stateLock) {
                job.completedChunks++;
                job.failedChunks++;
                job.addWarningLocked("分片 " + oneBasedIdx + "/" + job.totalChunks + " 识别失败：" + err);
                failPayload = job.toChunkFailedPayload(oneBasedIdx, err);
            }
            emit(job, "chunk_failed", failPayload);
        }
    }

    private AiQuestionExtractionParser.ParseOutcome extractChunkWithRetry(ImportJob job,
                                                                          ModelResolver.Resolved resolved,
                                                                          ModelParams params,
                                                                          DocumentChunker.TextChunk chunk,
                                                                          int oneBasedIdx,
                                                                          int chunkTarget) {
        Exception lastErr = null;
        int maxAttempts = 1 + retryBackoffMs.length;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            if (job.cancelled.get()) {
                throw new QuestionImportException("任务已取消");
            }
            try {
                return importService.extractChunk(
                        resolved, params, job.fileName, chunk, oneBasedIdx, job.totalChunks, chunkTarget, job.instruction);
            } catch (Exception e) {
                lastErr = e;
                if (job.cancelled.get()) {
                    throw new QuestionImportException("任务已取消");
                }
                boolean canSplit = isLikelyJsonTruncation(e)
                        && (chunk.text().length() > 1_200 || chunk.nonEmptyLines() > 15);
                if (canSplit && attempt == 0) {
                    List<DocumentChunker.TextChunk> halves = chunker.splitInHalf(chunk);
                    if (halves.size() == 2) {
                        log.info("[question-import-job] 分片 {} JSON 解析失败，触发自动二分重试: jobId={}",
                                oneBasedIdx, job.jobId);
                        sleepQuietly(retryBackoffMs[0]);
                        return extractSplitHalves(job, resolved, params, halves, oneBasedIdx, chunkTarget);
                    }
                }
                if (attempt < retryBackoffMs.length) {
                    sleepQuietly(retryBackoffMs[attempt]);
                }
            }
        }
        throw (lastErr instanceof RuntimeException re) ? re : new QuestionImportException(lastErr.getMessage(), lastErr);
    }

    private AiQuestionExtractionParser.ParseOutcome extractSplitHalves(ImportJob job,
                                                                       ModelResolver.Resolved resolved,
                                                                       ModelParams params,
                                                                       List<DocumentChunker.TextChunk> halves,
                                                                       int oneBasedIdx,
                                                                       int chunkTarget) {
        int halfTarget = Math.max(10, (chunkTarget + 1) / 2);
        List<QuestionImportDtos.ExtractedQuestion> merged = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String suggested = null;
        int succeeded = 0;

        for (int h = 0; h < halves.size(); h++) {
            if (job.cancelled.get()) {
                break;
            }
            try {
                AiQuestionExtractionParser.ParseOutcome sub = importService.extractChunk(
                        resolved, params, job.fileName, halves.get(h), oneBasedIdx, job.totalChunks, halfTarget, job.instruction);
                succeeded++;
                if (suggested == null && sub.suggestedSubjectName() != null && !sub.suggestedSubjectName().isBlank()) {
                    suggested = sub.suggestedSubjectName();
                }
                merged.addAll(sub.questions());
                warnings.addAll(sub.warnings());
            } catch (Exception ex) {
                warnings.add("子片段 " + (h + 1) + "/2 识别失败：" + ex.getMessage());
            }
        }
        if (succeeded == 0 || merged.isEmpty()) {
            throw new QuestionImportException("自动二分重试仍未能提取有效题目");
        }
        return new AiQuestionExtractionParser.ParseOutcome(
                suggested != null ? suggested : ImportFileTextExtractor.baseNameOf(job.fileName),
                merged,
                warnings
        );
    }

    private String commitAcceptedChunk(ImportJob job, List<QuestionImportDtos.ExtractedQuestion> accepted) {
        synchronized (job.commitLock) {
            if (job.cancelled.get()) {
                return null;
            }
            try {
                int batchSize = AiQuestionImportService.COMMIT_BATCH_SIZE;
                for (int start = 0; start < accepted.size(); start += batchSize) {
                    if (job.cancelled.get()) {
                        break;
                    }
                    int end = Math.min(accepted.size(), start + batchSize);
                    QuestionImportDtos.CommitRequest req = new QuestionImportDtos.CommitRequest();
                    req.setSubjectId(job.resolvedSubjectId);
                    if (job.resolvedSubjectId == null) {
                        req.setNewSubjectName(resolveNewSubjectName(job));
                    }
                    req.setSourceFileName(job.fileName);
                    req.setBatchId(job.resolvedBatchId);
                    req.setQuestions(new ArrayList<>(accepted.subList(start, end)));

                    QuestionImportDtos.CommitResponse resp = mcpBridge.importPersonalQuestions(job.userName, req);
                    synchronized (job.stateLock) {
                        if (resp.getSubjectId() != null) {
                            job.resolvedSubjectId = resp.getSubjectId();
                        }
                        if (resp.getSubjectName() != null && !resp.getSubjectName().isBlank()) {
                            job.resolvedSubjectName = resp.getSubjectName();
                        }
                        if (resp.getBatchId() != null) {
                            job.resolvedBatchId = resp.getBatchId();
                        }
                        if (job.via == null) {
                            job.via = resp.getVia();
                            job.mcpToolName = resp.getMcpToolName();
                        }
                        job.savedCount += resp.getSavedCount();
                        if (resp.getErrors() != null) {
                            for (String e : resp.getErrors()) {
                                job.addWarningLocked(e);
                            }
                        }
                    }
                }
                return null;
            } catch (Exception e) {
                log.warn("[question-import-job] 分片 MCP 入库失败: jobId={} msg={}", job.jobId, e.getMessage());
                return e.getMessage() == null ? "写入题库失败" : e.getMessage();
            }
        }
    }

    private String resolveNewSubjectName(ImportJob job) {
        if (job.targetNewSubjectName != null && !job.targetNewSubjectName.isBlank()) {
            return job.targetNewSubjectName;
        }
        synchronized (job.stateLock) {
            if (job.suggestedSubjectName != null && !job.suggestedSubjectName.isBlank()) {
                return job.suggestedSubjectName;
            }
        }
        return ImportFileTextExtractor.baseNameOf(job.fileName);
    }

    private int computeChunkTarget(ImportJob job) {
        synchronized (job.stateLock) {
            int remaining = job.effectiveMaxQuestions() - job.questions.size();
            if (remaining <= 0) {
                return 0;
            }
            return Math.min(PER_CHUNK_MAX_QUESTIONS, remaining);
        }
    }

    private void finishJob(ImportJob job) {
        Map<String, Object> donePayload;
        synchronized (job.stateLock) {
            if (job.cancelled.get()) {
                job.status = "CANCELLED";
            } else if (job.questions.isEmpty() && job.failedChunks > 0) {
                job.status = "FAILED";
                job.errorMessage = job.warnings.isEmpty()
                        ? "全部分片识别失败，请更换模型或检查文档内容"
                        : job.warnings.get(0);
            } else if (job.failedChunks > 0) {
                job.status = "PARTIAL";
            } else {
                job.status = "COMPLETED";
            }
            job.finishedAtMs = System.currentTimeMillis();
            donePayload = job.toDonePayload();
        }
        synchronized (job.emitterLock) {
            if ("FAILED".equals(job.status)) {
                emitLocked(job, "error", Map.of("message", job.errorMessage));
            } else {
                emitLocked(job, "done", donePayload);
            }
            for (SseEmitter emitter : job.emitters) {
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                }
            }
            job.emitters.clear();
        }
    }

    private void failJob(ImportJob job, String message) {
        synchronized (job.stateLock) {
            job.status = "FAILED";
            job.errorMessage = message;
            job.finishedAtMs = System.currentTimeMillis();
        }
        synchronized (job.emitterLock) {
            emitLocked(job, "error", Map.of("message", message));
            for (SseEmitter emitter : job.emitters) {
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                }
            }
            job.emitters.clear();
        }
    }

    private void emit(ImportJob job, String eventName, Object payload) {
        synchronized (job.emitterLock) {
            emitLocked(job, eventName, payload);
        }
    }

    private void emitLocked(ImportJob job, String eventName, Object payload) {
        if (job.emitters.isEmpty()) {
            return;
        }
        String json;
        try {
            json = MAPPER.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("[question-import-job] 序列化 SSE 事件失败: {}", e.getMessage());
            return;
        }
        List<SseEmitter> dead = new ArrayList<>();
        for (SseEmitter emitter : job.emitters) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(json));
            } catch (IOException | IllegalStateException e) {
                dead.add(emitter);
            }
        }
        if (!dead.isEmpty()) {
            job.emitters.removeAll(dead);
        }
    }

    private void sendSingle(SseEmitter emitter, String eventName, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(MAPPER.writeValueAsString(payload)));
        } catch (Exception ignored) {
        }
    }

    private void sendHeartbeatsAndPrune() {
        long now = System.currentTimeMillis();
        Map<String, Object> ping = Map.of("ts", Instant.ofEpochMilli(now).toEpochMilli());
        for (Map.Entry<String, ImportJob> entry : jobs.entrySet()) {
            ImportJob job = entry.getValue();
            if (job.isRunning()) {
                emit(job, "ping", ping);
            } else if (job.finishedAtMs > 0 && now - job.finishedAtMs > JOB_RETENTION_MS) {
                jobs.remove(entry.getKey(), job);
            }
        }
    }

    private ImportJob requireOwnedJob(String userName, String jobId) {
        String user = requireUser(userName);
        if (jobId == null || jobId.isBlank()) {
            throw new QuestionImportException("任务 ID 不能为空");
        }
        ImportJob job = jobs.get(jobId.trim());
        if (job == null) {
            throw new QuestionImportException("导入任务不存在或已过期，请重新上传文档");
        }
        if (!job.userName.equals(user)) {
            throw new QuestionImportException("无权访问该导入任务");
        }
        return job;
    }

    private static boolean isLikelyJsonTruncation(Exception e) {
        String msg = e.getMessage();
        if (msg == null) {
            return false;
        }
        return msg.contains("JSON") || msg.contains("返回为空") || msg.contains("未能从文档") || msg.contains("规范化");
    }

    private static int normalizeMaxQuestions(Integer raw) {
        if (raw == null || raw <= 0) {
            return 0; // 0 = 全部提取
        }
        return Math.min(raw, MAX_TOTAL_QUESTIONS);
    }

    private static String requireUser(String userName) {
        if (userName == null || userName.isBlank()) {
            throw new QuestionImportException("未获取到当前登录用户身份，请重新登录");
        }
        return userName.trim();
    }

    private static void sleepQuietly(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static final class ImportJob {
        final String jobId;
        final String userName;
        final String fileName;
        final String fileType;
        final int originalChars;
        final boolean truncated;
        final String modelUsed;
        /** 0 = 全部提取（受 MAX_TOTAL_QUESTIONS 兜底） */
        final int maxQuestions;
        final boolean autoCommit;
        final String targetNewSubjectName;
        final String instruction;
        final int totalChunks;

        final Object stateLock = new Object();
        final Object commitLock = new Object();
        final Object emitterLock = new Object();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicBoolean quotaReached = new AtomicBoolean(false);
        final QuestionDeduplicator deduplicator = new QuestionDeduplicator();
        final CopyOnWriteArrayList<SseEmitter> emitters = new CopyOnWriteArrayList<>();

        volatile String status = "RUNNING";
        volatile String errorMessage;
        volatile long finishedAtMs = 0L;

        String suggestedSubjectName;
        Long resolvedSubjectId;
        String resolvedSubjectName;
        Long resolvedBatchId;
        String via;
        String mcpToolName;
        int completedChunks = 0;
        int failedChunks = 0;
        int savedCount = 0;
        final List<QuestionImportDtos.ExtractedQuestion> questions = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();

        ImportJob(String jobId,
                  String userName,
                  String fileName,
                  String fileType,
                  int originalChars,
                  boolean truncated,
                  String modelUsed,
                  int maxQuestions,
                  boolean autoCommit,
                  Long targetSubjectId,
                  String targetNewSubjectName,
                  String instruction,
                  int totalChunks) {
            this.jobId = jobId;
            this.userName = userName;
            this.fileName = fileName;
            this.fileType = fileType;
            this.originalChars = originalChars;
            this.truncated = truncated;
            this.modelUsed = modelUsed;
            this.maxQuestions = maxQuestions;
            this.autoCommit = autoCommit;
            this.resolvedSubjectId = targetSubjectId;
            this.targetNewSubjectName = targetNewSubjectName;
            this.instruction = instruction;
            this.totalChunks = totalChunks;
        }

        boolean isRunning() {
            return "RUNNING".equals(status);
        }

        boolean isTerminal() {
            return !isRunning();
        }

        int effectiveMaxQuestions() {
            return maxQuestions <= 0 ? MAX_TOTAL_QUESTIONS : Math.min(maxQuestions, MAX_TOTAL_QUESTIONS);
        }

        void addWarning(String w) {
            synchronized (stateLock) {
                addWarningLocked(w);
            }
        }

        void addWarningLocked(String w) {
            if (w != null && !w.isBlank() && warnings.size() < 100) {
                warnings.add(w);
            }
        }

        Map<String, Object> toStartedPayload() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("jobId", jobId);
            m.put("fileName", fileName);
            m.put("totalChunks", totalChunks);
            m.put("maxQuestions", maxQuestions);
            m.put("autoCommit", autoCommit);
            m.put("modelUsed", modelUsed);
            return m;
        }

        Map<String, Object> toChunkDonePayload(int chunkIndex,
                                               List<QuestionImportDtos.ExtractedQuestion> newQuestions,
                                               String warning) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("jobId", jobId);
            m.put("chunkIndex", chunkIndex);
            m.put("totalChunks", totalChunks);
            m.put("completedChunks", completedChunks);
            m.put("failedChunks", failedChunks);
            m.put("extractedCount", questions.size());
            m.put("dedupedCount", deduplicator.totalDuplicates());
            m.put("savedCount", savedCount);
            m.put("subjectId", resolvedSubjectId);
            m.put("subjectName", resolvedSubjectName);
            m.put("batchId", resolvedBatchId);
            m.put("via", via);
            m.put("mcpToolName", mcpToolName);
            m.put("suggestedSubjectName", suggestedSubjectName);
            m.put("newQuestions", newQuestions);
            if (warning != null && !warning.isBlank()) {
                m.put("warning", warning);
            }
            return m;
        }

        Map<String, Object> toChunkFailedPayload(int chunkIndex, String error) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("jobId", jobId);
            m.put("chunkIndex", chunkIndex);
            m.put("totalChunks", totalChunks);
            m.put("completedChunks", completedChunks);
            m.put("failedChunks", failedChunks);
            m.put("extractedCount", questions.size());
            m.put("dedupedCount", deduplicator.totalDuplicates());
            m.put("savedCount", savedCount);
            m.put("error", error);
            return m;
        }

        Map<String, Object> toDonePayload() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("jobId", jobId);
            m.put("status", status);
            m.put("fileName", fileName);
            m.put("fileType", fileType);
            m.put("extractedChars", originalChars);
            m.put("truncated", truncated);
            m.put("modelUsed", modelUsed);
            m.put("suggestedSubjectName",
                    suggestedSubjectName != null ? suggestedSubjectName : ImportFileTextExtractor.baseNameOf(fileName));
            m.put("totalChunks", totalChunks);
            m.put("completedChunks", completedChunks);
            m.put("failedChunks", failedChunks);
            m.put("totalExtracted", questions.size());
            m.put("dedupedCount", deduplicator.totalDuplicates());
            m.put("totalSaved", savedCount);
            m.put("subjectId", resolvedSubjectId);
            m.put("subjectName", resolvedSubjectName);
            m.put("batchId", resolvedBatchId);
            m.put("via", via);
            m.put("mcpToolName", mcpToolName);
            m.put("warnings", new ArrayList<>(warnings));
            return m;
        }

        QuestionImportDtos.JobSnapshotResponse toSnapshot() {
            synchronized (stateLock) {
                QuestionImportDtos.JobSnapshotResponse s = new QuestionImportDtos.JobSnapshotResponse();
                s.setJobId(jobId);
                s.setStatus(status);
                s.setFileName(fileName);
                s.setFileType(fileType);
                s.setOriginalChars(originalChars);
                s.setTruncated(truncated);
                s.setModelUsed(modelUsed);
                s.setSuggestedSubjectName(
                        suggestedSubjectName != null ? suggestedSubjectName : ImportFileTextExtractor.baseNameOf(fileName));
                s.setAutoCommit(autoCommit);
                s.setMaxQuestions(maxQuestions);
                s.setTotalChunks(totalChunks);
                s.setCompletedChunks(completedChunks);
                s.setFailedChunks(failedChunks);
                s.setExtractedCount(questions.size());
                s.setDedupedCount(deduplicator.totalDuplicates());
                s.setSavedCount(savedCount);
                s.setSubjectId(resolvedSubjectId);
                s.setSubjectName(resolvedSubjectName);
                s.setBatchId(resolvedBatchId);
                s.setVia(via);
                s.setMcpToolName(mcpToolName);
                s.setQuestions(new ArrayList<>(questions));
                s.setWarnings(new ArrayList<>(warnings));
                s.setErrorMessage(errorMessage);
                return s;
            }
        }

        QuestionImportDtos.CancelJobResponse toCancelResponse() {
            synchronized (stateLock) {
                QuestionImportDtos.CancelJobResponse r = new QuestionImportDtos.CancelJobResponse();
                r.setJobId(jobId);
                r.setStatus(isRunning() ? "CANCELLING" : status);
                r.setCompletedChunks(completedChunks);
                r.setTotalChunks(totalChunks);
                r.setExtractedCount(questions.size());
                r.setSavedCount(savedCount);
                r.setSubjectId(resolvedSubjectId);
                r.setSubjectName(resolvedSubjectName);
                r.setBatchId(resolvedBatchId);
                return r;
            }
        }
    }
}
