package org.leon.loggingmodule.storage.disk;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * 磁盘 JSONL 序列化专用的 {@link ObjectMapper}，与业务 Web 层的 Jackson 定制互不干扰。
 */
final class DiskAuditObjectMapper {

    private static final ObjectMapper INSTANCE = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private DiskAuditObjectMapper() {
    }

    static ObjectMapper get() {
        return INSTANCE;
    }
}
