package org.leon.aimodule.questionimport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.leon.aimodule.chat.service.ModelParams;
import org.leon.aimodule.chat.service.ModelResolver;
import org.leon.aimodule.chat.stream.ChatModelGateway;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuestionImportJobManagerTest {

    private QuestionImportJobManager manager;

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.shutdown();
        }
    }

    @Test
    void multiChunkAutoCommitReusesSingleSubjectAndBatchAndDeduplicates() throws Exception {
        ImportFileTextExtractor extractor = new ImportFileTextExtractor();
        DocumentChunker chunker = new DocumentChunker();
        AiQuestionExtractionParser parser = new AiQuestionExtractionParser();
        ModelResolver resolver = mockResolver();
        ChatModelGateway gateway = mock(ChatModelGateway.class);

        AtomicInteger callNo = new AtomicInteger(0);
        when(gateway.stream(anyList(), any(), anyString(), any(), any())).thenAnswer(inv -> {
            int n = callNo.incrementAndGet();
            String json = """
                    {
                      "suggestedSubjectName": "四六级高频词",
                      "questions": [
                        {"type":3,"title":"词条 %d 的含义是否正确？","options":[],"answerJson":"true","analysis":"ok","difficulty":1,"tags":["词汇"]},
                        {"type":3,"title":"公共重复测试题","options":[],"answerJson":"true","analysis":"ok","difficulty":1,"tags":["词汇"]}
                      ]
                    }
                    """.formatted(n);
            return Flux.just(textChunk(json));
        });

        PracticeMcpBridge bridge = mock(PracticeMcpBridge.class);
        List<QuestionImportDtos.CommitRequest> capturedCommits = Collections.synchronizedList(new ArrayList<>());
        when(bridge.importPersonalQuestions(anyString(), any())).thenAnswer(inv -> {
            QuestionImportDtos.CommitRequest req = inv.getArgument(1);
            capturedCommits.add(req);
            QuestionImportDtos.CommitResponse resp = new QuestionImportDtos.CommitResponse();
            resp.setVia("mcp");
            resp.setMcpToolName("importPersonalQuestions");
            resp.setSubjectId(req.getSubjectId() == null ? 55L : req.getSubjectId());
            resp.setSubjectName("四六级高频词");
            resp.setBatchId(req.getBatchId() == null ? 901L : req.getBatchId());
            resp.setTotalRequested(req.getQuestions().size());
            resp.setSavedCount(req.getQuestions().size());
            resp.setFailedCount(0);
            return resp;
        });

        AiQuestionImportService service = new AiQuestionImportService(extractor, parser, resolver, gateway, bridge);
        manager = new QuestionImportJobManager(extractor, chunker, service, bridge, 3, new long[]{0L, 0L});

        // 105 行词表 => 按 35 行/片切出 3 片
        StringBuilder doc = new StringBuilder();
        for (int i = 1; i <= 105; i++) {
            doc.append(i).append(". word").append(i).append(" v. 释义").append(i).append('\n');
        }

        QuestionImportDtos.CreateJobResponse created = manager.createJob(
                "alice", doc.toString().getBytes(StandardCharsets.UTF_8), "vocab700.txt",
                "gpt-4o", 0, "四六级词汇", true, null, null);
        assertEquals(3, created.getTotalChunks());

        QuestionImportDtos.JobSnapshotResponse done = waitTerminal(manager, "alice", created.getJobId());
        assertEquals("COMPLETED", done.getStatus());
        assertEquals(3, done.getCompletedChunks());
        assertEquals(0, done.getFailedChunks());
        // 3 片各 2 题，其中“公共重复测试题”重复 2 次 => 唯一 4 题
        assertEquals(4, done.getExtractedCount());
        assertEquals(2, done.getDedupedCount());
        assertEquals(4, done.getSavedCount());
        assertEquals(55L, done.getSubjectId());
        assertEquals(901L, done.getBatchId());

        // 验证第 1 批建科+建批，后续批次全部复用同一 subjectId=55 & batchId=901
        assertEquals(3, capturedCommits.size());
        assertNull(capturedCommits.get(0).getSubjectId());
        assertNull(capturedCommits.get(0).getBatchId());
        for (int i = 1; i < capturedCommits.size(); i++) {
            assertEquals(55L, capturedCommits.get(i).getSubjectId());
            assertEquals(901L, capturedCommits.get(i).getBatchId());
        }

        // 跨用户访问必须拒绝
        assertThrows(QuestionImportException.class, () -> manager.getSnapshot("bob", created.getJobId()));
        assertThrows(QuestionImportException.class, () -> manager.cancelJob("bob", created.getJobId()));
    }

    @Test
    void jsonTruncationTriggersBinarySplitSelfHealing() throws Exception {
        ImportFileTextExtractor extractor = new ImportFileTextExtractor();
        DocumentChunker chunker = new DocumentChunker();
        AiQuestionExtractionParser parser = new AiQuestionExtractionParser();
        ModelResolver resolver = mockResolver();
        ChatModelGateway gateway = mock(ChatModelGateway.class);

        AtomicInteger calls = new AtomicInteger(0);
        when(gateway.stream(anyList(), any(), anyString(), any(), any())).thenAnswer(inv -> {
            int n = calls.incrementAndGet();
            if (n == 1) {
                // 模拟首次输出被截断的非法 JSON
                return Flux.just(textChunk("{\"questions\":[{\"type\":3,\"title\":\"截断"));
            }
            String ok = """
                    {"suggestedSubjectName":"高数","questions":[{"type":3,"title":"子片恢复题目 %d","options":[],"answerJson":"true","analysis":"ok","difficulty":1,"tags":["高数"]}]}
                    """.formatted(n);
            return Flux.just(textChunk(ok));
        });

        PracticeMcpBridge bridge = mock(PracticeMcpBridge.class);
        AiQuestionImportService service = new AiQuestionImportService(extractor, parser, resolver, gateway, bridge);
        manager = new QuestionImportJobManager(extractor, chunker, service, bridge, 2, new long[]{0L, 0L});

        // 24 行（>15 行），触发二分自愈
        StringBuilder doc = new StringBuilder();
        for (int i = 1; i <= 24; i++) {
            doc.append("word").append(i).append(" n. 概念").append(i).append('\n');
        }

        QuestionImportDtos.CreateJobResponse created = manager.createJob(
                "alice", doc.toString().getBytes(StandardCharsets.UTF_8), "math.txt",
                "gpt-4o", 0, "", false, null, null);
        assertEquals(1, created.getTotalChunks());

        QuestionImportDtos.JobSnapshotResponse done = waitTerminal(manager, "alice", created.getJobId());
        assertEquals("COMPLETED", done.getStatus());
        assertEquals(2, done.getExtractedCount());
        assertEquals(3, calls.get()); // 1 次失败 + 2 个二分半片成功
    }

    @Test
    void maxQuestionsQuotaCapsTotalExtractedAndPartialFailureDegradesGracefully() throws Exception {
        ImportFileTextExtractor extractor = new ImportFileTextExtractor();
        DocumentChunker chunker = new DocumentChunker();
        AiQuestionExtractionParser parser = new AiQuestionExtractionParser();
        ModelResolver resolver = mockResolver();
        ChatModelGateway gateway = mock(ChatModelGateway.class);

        AtomicInteger calls = new AtomicInteger(0);
        when(gateway.stream(anyList(), any(), anyString(), any(), any())).thenAnswer(inv -> {
            int n = calls.incrementAndGet();
            if (n == 1) {
                return Flux.error(new RuntimeException("upstream 502"));
            }
            String ok = """
                    {
                      "suggestedSubjectName": "网络",
                      "questions": [
                        {"type":3,"title":"网络题 A-%d","options":[],"answerJson":"true","analysis":"ok","difficulty":1,"tags":["网络"]},
                        {"type":3,"title":"网络题 B-%d","options":[],"answerJson":"false","analysis":"ok","difficulty":1,"tags":["网络"]},
                        {"type":3,"title":"网络题 C-%d","options":[],"answerJson":"true","analysis":"ok","difficulty":1,"tags":["网络"]}
                      ]
                    }
                    """.formatted(n, n, n);
            return Flux.just(textChunk(ok));
        });

        PracticeMcpBridge bridge = mock(PracticeMcpBridge.class);
        AiQuestionImportService service = new AiQuestionImportService(extractor, parser, resolver, gateway, bridge);
        // concurrency = 1 保证确定性顺序执行
        manager = new QuestionImportJobManager(extractor, chunker, service, bridge, 1, new long[]{0L});

        StringBuilder doc = new StringBuilder();
        for (int i = 1; i <= 105; i++) {
            doc.append("item").append(i).append(" 说明").append(i).append('\n');
        }

        // 上限 4 题：第 1 片重试后失败，第 2 片产出 3 题，第 3 片产出 3 题但被截断到剩余 1 题 => 总共 4 题
        QuestionImportDtos.CreateJobResponse created = manager.createJob(
                "alice", doc.toString().getBytes(StandardCharsets.UTF_8), "net.txt",
                "gpt-4o", 4, "", false, null, null);
        // 第 1 片失败 1 次后重试命中第 2 次调用即成功，测试总题数绝不超过 4
        QuestionImportDtos.JobSnapshotResponse done = waitTerminal(manager, "alice", created.getJobId());
        assertEquals(4, done.getExtractedCount());
        assertTrue("COMPLETED".equals(done.getStatus()) || "PARTIAL".equals(done.getStatus()));
    }

    @Test
    void commitQuestionsAutoBatchesOver60ItemsIntoSingleSubjectAndBatch() {
        PracticeMcpBridge bridge = mock(PracticeMcpBridge.class);
        List<QuestionImportDtos.CommitRequest> calls = new ArrayList<>();
        when(bridge.importPersonalQuestions(anyString(), any())).thenAnswer(inv -> {
            QuestionImportDtos.CommitRequest sub = inv.getArgument(1);
            calls.add(sub);
            QuestionImportDtos.CommitResponse r = new QuestionImportDtos.CommitResponse();
            r.setVia("mcp");
            r.setMcpToolName("importPersonalQuestions");
            r.setSubjectId(sub.getSubjectId() == null ? 77L : sub.getSubjectId());
            r.setSubjectName("大题库");
            r.setBatchId(sub.getBatchId() == null ? 500L : sub.getBatchId());
            r.setTotalRequested(sub.getQuestions().size());
            r.setSavedCount(sub.getQuestions().size());
            r.setFailedCount(0);
            r.setQuestionIds(List.of(1L));
            return r;
        });

        AiQuestionImportService service = new AiQuestionImportService(
                new ImportFileTextExtractor(),
                new AiQuestionExtractionParser(),
                mock(ModelResolver.class),
                mock(ChatModelGateway.class),
                bridge);

        List<QuestionImportDtos.ExtractedQuestion> qs = new ArrayList<>();
        for (int i = 1; i <= 135; i++) {
            qs.add(new QuestionImportDtos.ExtractedQuestion(
                    3, "批量导入题目 " + i, List.of(), "true", "ok", 1, List.of("词库")));
        }
        QuestionImportDtos.CommitRequest req = new QuestionImportDtos.CommitRequest();
        req.setNewSubjectName("大题库");
        req.setSourceFileName("big.docx");
        req.setQuestions(qs);

        QuestionImportDtos.CommitResponse resp = service.commitQuestions("alice", req);

        assertEquals(3, calls.size());
        assertEquals(60, calls.get(0).getQuestions().size());
        assertEquals(60, calls.get(1).getQuestions().size());
        assertEquals(15, calls.get(2).getQuestions().size());
        assertNull(calls.get(0).getBatchId());
        assertEquals(500L, calls.get(1).getBatchId());
        assertEquals(77L, calls.get(1).getSubjectId());
        assertEquals(500L, calls.get(2).getBatchId());
        assertEquals(77L, calls.get(2).getSubjectId());

        assertEquals(135, resp.getTotalRequested());
        assertEquals(135, resp.getSavedCount());
        assertEquals(77L, resp.getSubjectId());
        assertEquals(500L, resp.getBatchId());
        assertNotNull(resp.getVia());
    }

    private static ChatModelGateway.ChatChunk textChunk(String text) {
        return new ChatModelGateway.ChatChunk(text, null, "stop", null, null, null);
    }

    private static ModelResolver mockResolver() {
        ModelResolver resolver = mock(ModelResolver.class);
        ModelParams params = new ModelParams("gpt-4o", 0.3, 4096, false);
        when(resolver.resolve(anyString(), any(), any(), any())).thenReturn(new ModelResolver.Resolved(params, null));
        return resolver;
    }

    private static QuestionImportDtos.JobSnapshotResponse waitTerminal(
            QuestionImportJobManager mgr, String user, String jobId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            QuestionImportDtos.JobSnapshotResponse snap = mgr.getSnapshot(user, jobId);
            if (!"RUNNING".equals(snap.getStatus())) {
                return snap;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("导入任务等待超时");
    }
}
