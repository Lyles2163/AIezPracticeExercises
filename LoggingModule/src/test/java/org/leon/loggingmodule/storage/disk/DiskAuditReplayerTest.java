package org.leon.loggingmodule.storage.disk;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.leon.loggingmodule.config.AuditProperties;
import org.leon.loggingmodule.model.AiCallEvent;
import org.leon.loggingmodule.model.ApiCallEvent;
import org.leon.loggingmodule.storage.AsyncAuditStorage;
import org.leon.loggingmodule.storage.AuditEventSink;
import org.leon.loggingmodule.storage.AuditMetrics;
import org.leon.loggingmodule.storage.JdbcAuditBatchWriter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class DiskAuditReplayerTest {

    @TempDir
    Path tempDir;

    private JdbcTemplate jdbc;
    private JdbcAuditBatchWriter jdbcWriter;

    @BeforeEach
    void setUp() {
        String dbName = "replay_test_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl("jdbc:h2:mem:" + dbName + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        ds.setUsername("sa");
        ds.setPassword("");
        this.jdbc = new JdbcTemplate(ds);

        jdbc.execute("""
                CREATE TABLE sys_api_call_log (
                  id BIGINT AUTO_INCREMENT PRIMARY KEY,
                  trace_id VARCHAR(64) NOT NULL DEFAULT '',
                  span_id VARCHAR(64),
                  user_id BIGINT,
                  user_name VARCHAR(64),
                  source_service VARCHAR(64) NOT NULL,
                  target_service VARCHAR(64) NOT NULL,
                  http_method VARCHAR(10) NOT NULL,
                  request_uri VARCHAR(512) NOT NULL,
                  handler_method VARCHAR(256),
                  remote_addr VARCHAR(64),
                  user_agent VARCHAR(256),
                  request_size INT,
                  response_size INT,
                  status_code SMALLINT NOT NULL,
                  error_code VARCHAR(32),
                  error_msg VARCHAR(512),
                  cost_ms INT NOT NULL,
                  create_time TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                )
                """);

        jdbc.execute("""
                CREATE TABLE sys_ai_call_log (
                  id BIGINT AUTO_INCREMENT PRIMARY KEY,
                  trace_id VARCHAR(64) NOT NULL DEFAULT '',
                  user_id BIGINT,
                  user_name VARCHAR(64),
                  conversation_id BIGINT,
                  message_id BIGINT,
                  service_type VARCHAR(16) NOT NULL,
                  provider VARCHAR(64),
                  model_key VARCHAR(64),
                  upstream_model VARCHAR(128),
                  prompt_tokens INT,
                  completion_tokens INT,
                  reasoning_tokens INT,
                  total_tokens INT,
                  cost_ms INT NOT NULL,
                  status VARCHAR(16) NOT NULL,
                  error_msg VARCHAR(255),
                  create_time TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                )
                """);

        jdbc.execute("""
                CREATE TABLE sys_ai_usage_log (
                  id BIGINT AUTO_INCREMENT PRIMARY KEY,
                  user_id BIGINT NOT NULL,
                  user_name VARCHAR(64) NOT NULL,
                  service_type VARCHAR(16) NOT NULL,
                  model_key VARCHAR(64) NOT NULL,
                  prompt_tokens INT NOT NULL DEFAULT 0,
                  completion_tokens INT NOT NULL DEFAULT 0,
                  total_tokens INT NOT NULL DEFAULT 0,
                  stat_date DATE NOT NULL,
                  create_time TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                  CONSTRAINT uk_user_model_date UNIQUE (user_id, model_key, stat_date)
                )
                """);

        this.jdbcWriter = new JdbcAuditBatchWriter(ds, new AuditProperties());
    }

    @Test
    void dbOutageFallbackThenReplay_persistsAllRowsToH2AndArchivesFile() throws Exception {
        AuditProperties props = new AuditProperties();
        props.setFlushIntervalSeconds(60);
        props.setBatchSize(10);
        AuditMetrics metrics = new AuditMetrics();

        AtomicBoolean dbDown = new AtomicBoolean(true);
        AuditEventSink flakySink = new AuditEventSink() {
            @Override
            public void writeApiCalls(List<ApiCallEvent> events) {
                if (dbDown.get()) {
                    throw new RuntimeException("DB outage");
                }
                jdbcWriter.writeApiCalls(events);
            }

            @Override
            public void writeAiCalls(List<AiCallEvent> events) {
                if (dbDown.get()) {
                    throw new RuntimeException("DB outage");
                }
                jdbcWriter.writeAiCalls(events);
            }
        };

        try (DiskAuditFileWriter fileWriter = new DiskAuditFileWriter(tempDir, 1024 * 1024, 10 * 1024 * 1024, 7, metrics)) {
            AsyncAuditStorage storage = new AsyncAuditStorage(props, flakySink, metrics, fileWriter);
            DiskAuditReplayer replayer = new DiskAuditReplayer(fileWriter, flakySink, metrics, 10, false, 60, false);
            try {
                // 1. DB 宕机，写入自动落盘兜底
                storage.enqueue(sampleApi("trace-outage-1"));
                storage.enqueue(sampleAi("trace-outage-2"));
                storage.flushNow();

                assertThat(metrics.getFailed()).isEqualTo(2);
                assertThat(metrics.getDiskWritten()).isEqualTo(2);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_api_call_log", Integer.class)).isZero();

                // 2. DB 恢复，执行补录
                dbDown.set(false);
                int replayed = replayer.replayNow();

                assertThat(replayed).isEqualTo(2);
                assertThat(metrics.getDiskReplayed()).isEqualTo(2);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_api_call_log", Integer.class)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_ai_call_log", Integer.class)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_ai_usage_log", Integer.class)).isEqualTo(1);

                // 3. 原文件应已移入 archived/
                assertThat(fileWriter.sealAndListReplayableFiles()).isEmpty();
                assertThat(Files.list(fileWriter.getArchivedDir()).toList()).hasSize(1);
            } finally {
                replayer.shutdown();
                storage.shutdown();
            }
        }
    }

    @Test
    void corruptedLine_isIsolatedAndHealthyRecordsStillReplay() throws Exception {
        AuditMetrics metrics = new AuditMetrics();
        try (DiskAuditFileWriter fileWriter = new DiskAuditFileWriter(tempDir, 1024 * 1024, 10 * 1024 * 1024, 7, metrics)) {
            fileWriter.writeEvent(sampleApi("trace-good-1"));
            List<Path> files = fileWriter.sealAndListReplayableFiles();
            Path file = files.get(0);
            // 手动追加一行损坏 JSON 与另一条合法记录
            String goodLine = Files.readAllLines(file, StandardCharsets.UTF_8).get(0)
                    .replace("trace-good-1", "trace-good-2");
            Files.writeString(file, "{BROKEN_JSON\n" + goodLine + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.APPEND);

            DiskAuditReplayer replayer = new DiskAuditReplayer(fileWriter, jdbcWriter, metrics, 10, true, 60, false);
            int replayed = replayer.replayNow();

            assertThat(replayed).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_api_call_log", Integer.class)).isEqualTo(2);
            assertThat(Files.exists(file)).isFalse(); // deleteAfterReplay = true
            assertThat(Files.list(fileWriter.getCorruptedDir()).toList()).hasSize(1);
        }
    }

    @Test
    void partialBatchFailure_rewritesOnlyRemainingLinesWithoutDuplicateInsert() {
        AuditMetrics metrics = new AuditMetrics();
        List<String> persistedTraceIds = new ArrayList<>();
        AtomicBoolean failSecondBatch = new AtomicBoolean(true);

        AuditEventSink partialSink = new AuditEventSink() {
            private int batchCalls = 0;

            @Override
            public void writeApiCalls(List<ApiCallEvent> events) {
                batchCalls++;
                if (batchCalls == 2 && failSecondBatch.get()) {
                    throw new RuntimeException("transient DB error on batch 2");
                }
                for (ApiCallEvent e : events) {
                    persistedTraceIds.add(e.getTraceId());
                }
            }

            @Override
            public void writeAiCalls(List<AiCallEvent> events) {
            }
        };

        try (DiskAuditFileWriter fileWriter = new DiskAuditFileWriter(tempDir, 1024 * 1024, 10 * 1024 * 1024, 7, metrics)) {
            fileWriter.writeEvents(List.of(
                    sampleApi("t-1"),
                    sampleApi("t-2"),
                    sampleApi("t-3"),
                    sampleApi("t-4")));

            // batchSize=2：第 1 批 (t-1, t-2) 成功，第 2 批 (t-3, t-4) 失败
            DiskAuditReplayer replayer = new DiskAuditReplayer(fileWriter, partialSink, metrics, 2, false, 60, false);
            int firstRound = replayer.replayNow();
            assertThat(firstRound).isEqualTo(2);
            assertThat(persistedTraceIds).containsExactly("t-1", "t-2");

            // 恢复后再次补录：仅补录剩余的 t-3, t-4，不重复插入 t-1, t-2
            failSecondBatch.set(false);
            int secondRound = replayer.replayNow();
            assertThat(secondRound).isEqualTo(2);
            assertThat(persistedTraceIds).containsExactly("t-1", "t-2", "t-3", "t-4");
            assertThat(fileWriter.sealAndListReplayableFiles()).isEmpty();
        }
    }

    private static ApiCallEvent sampleApi(String traceId) {
        return ApiCallEvent.builder()
                .traceId(traceId)
                .userId(7L)
                .userName("leon")
                .sourceService("gateway")
                .targetService("UserModuleServer")
                .httpMethod("GET")
                .requestUri("/user/profile")
                .statusCode(200)
                .costMs(15)
                .createTime(LocalDateTime.now())
                .build();
    }

    private static AiCallEvent sampleAi(String traceId) {
        return AiCallEvent.builder()
                .traceId(traceId)
                .userId(7L)
                .userName("leon")
                .serviceType(AiCallEvent.SERVICE_CHAT)
                .provider("deepseek")
                .modelKey("deepseek-chat")
                .promptTokens(80)
                .completionTokens(40)
                .costMs(200)
                .status(AiCallEvent.STATUS_DONE)
                .createTime(LocalDateTime.now())
                .build();
    }
}
