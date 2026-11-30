package org.leon.loggingmodule.storage.disk;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.leon.loggingmodule.model.AiCallEvent;
import org.leon.loggingmodule.model.ApiCallEvent;
import org.leon.loggingmodule.model.BizAuditEvent;
import org.leon.loggingmodule.storage.AuditMetrics;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DiskAuditFileWriterTest {

    @TempDir
    Path tempDir;

    @Test
    void writeEvents_roundTripsApiAiAndBizEventsLosslessly() throws Exception {
        AuditMetrics metrics = new AuditMetrics();
        LocalDateTime now = LocalDateTime.of(2026, 11, 30, 10, 15, 30, 123_000_000);
        try (DiskAuditFileWriter writer = new DiskAuditFileWriter(tempDir, 1024 * 1024, 10 * 1024 * 1024, 7, metrics)) {
            int written = writer.writeEvents(List.of(
                    ApiCallEvent.builder()
                            .traceId("trace-api-1")
                            .userId(7L)
                            .userName("leon")
                            .sourceService("gateway")
                            .targetService("UserModuleServer")
                            .httpMethod("GET")
                            .requestUri("/user/profile")
                            .statusCode(200)
                            .costMs(18)
                            .createTime(now)
                            .build(),
                    AiCallEvent.builder()
                            .traceId("trace-ai-1")
                            .userId(7L)
                            .userName("leon")
                            .conversationId(10L)
                            .messageId(20L)
                            .serviceType(AiCallEvent.SERVICE_CHAT)
                            .provider("deepseek")
                            .modelKey("deepseek-reasoner")
                            .promptTokens(100)
                            .completionTokens(60)
                            .reasoningTokens(25)
                            .costMs(400)
                            .status(AiCallEvent.STATUS_DONE)
                            .createTime(now)
                            .build(),
                    BizAuditEvent.builder()
                            .traceId("trace-biz-1")
                            .userId(7L)
                            .userName("leon")
                            .targetService("PracticeModuleServer")
                            .bizType("OJ_SUBMIT")
                            .bizDesc("提交OJ判题")
                            .success(true)
                            .costMs(33)
                            .createTime(now)
                            .build()
            ));
            assertThat(written).isEqualTo(3);
            assertThat(metrics.getDiskWritten()).isEqualTo(3);

            List<Path> files = writer.sealAndListReplayableFiles();
            assertThat(files).hasSize(1);
            List<String> lines = Files.readAllLines(files.get(0), StandardCharsets.UTF_8);
            assertThat(lines).hasSize(3);

            ObjectMapper mapper = DiskAuditObjectMapper.get();
            DiskAuditRecord r0 = mapper.readValue(lines.get(0), DiskAuditRecord.class);
            assertThat(r0.getEventType()).isEqualTo(DiskAuditRecord.TYPE_API);
            ApiCallEvent api = mapper.treeToValue(r0.getPayload(), ApiCallEvent.class);
            assertThat(api.getTraceId()).isEqualTo("trace-api-1");
            assertThat(api.getUserId()).isEqualTo(7L);
            assertThat(api.getCreateTime()).isEqualTo(now);

            DiskAuditRecord r1 = mapper.readValue(lines.get(1), DiskAuditRecord.class);
            assertThat(r1.getEventType()).isEqualTo(DiskAuditRecord.TYPE_AI);
            AiCallEvent ai = mapper.treeToValue(r1.getPayload(), AiCallEvent.class);
            assertThat(ai.getReasoningTokens()).isEqualTo(25);
            assertThat(ai.resolvedTotalTokens()).isEqualTo(160);

            DiskAuditRecord r2 = mapper.readValue(lines.get(2), DiskAuditRecord.class);
            assertThat(r2.getEventType()).isEqualTo(DiskAuditRecord.TYPE_BIZ);
            BizAuditEvent biz = mapper.treeToValue(r2.getPayload(), BizAuditEvent.class);
            assertThat(biz.getBizType()).isEqualTo("OJ_SUBMIT");
        }
    }

    @Test
    void writeEvents_rollsOverWhenExceedingMaxFileSize() {
        AuditMetrics metrics = new AuditMetrics();
        // 单文件阈值 300 字节，写 4 条必然滚动成多个文件
        try (DiskAuditFileWriter writer = new DiskAuditFileWriter(tempDir, 300, 1024 * 1024, 7, metrics)) {
            for (int i = 0; i < 4; i++) {
                writer.writeEvent(sampleApi("trace-roll-" + i));
            }
            List<Path> files = writer.sealAndListReplayableFiles();
            assertThat(files.size()).isGreaterThanOrEqualTo(2);
            assertThat(files.get(0).getFileName().toString()).endsWith("-001.jsonl");
            assertThat(files.get(1).getFileName().toString()).endsWith("-002.jsonl");
        }
    }

    @Test
    void writeEvents_evictsOldestFilesWhenExceedingTotalQuota() throws Exception {
        AuditMetrics metrics = new AuditMetrics();
        // 单文件 300 字节，总容量 600 字节；写入 6 条会触发旧文件淘汰
        try (DiskAuditFileWriter writer = new DiskAuditFileWriter(tempDir, 300, 600, 7, metrics)) {
            for (int i = 0; i < 6; i++) {
                writer.writeEvent(sampleApi("trace-quota-" + i));
                Thread.sleep(5);
            }
            List<Path> remaining = writer.sealAndListReplayableFiles();
            long totalSize = 0;
            for (Path p : remaining) {
                totalSize += Files.size(p);
            }
            assertThat(remaining.size()).isLessThan(6);
            assertThat(totalSize).isLessThanOrEqualTo(900);
        }
    }

    private static ApiCallEvent sampleApi(String traceId) {
        return ApiCallEvent.builder()
                .traceId(traceId)
                .userId(1L)
                .userName("leon")
                .sourceService("gateway")
                .targetService("UserModuleServer")
                .httpMethod("GET")
                .requestUri("/user/profile")
                .statusCode(200)
                .costMs(10)
                .createTime(LocalDateTime.now())
                .build();
    }
}
