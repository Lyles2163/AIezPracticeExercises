package org.leon.loggingmodule.storage.disk;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;

/**
 * JSONL 磁盘文件单行包装结构。
 * 使用显式构造器与 getter/setter，不依赖 IDE 注解处理器即可直接被解析与序列化。
 */
public class DiskAuditRecord {

    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String TYPE_API = "API";
    public static final String TYPE_AI = "AI";
    public static final String TYPE_BIZ = "BIZ";

    private int schemaVersion;
    private String eventType;
    private LocalDateTime failedAt;
    private JsonNode payload;

    public DiskAuditRecord() {
    }

    public DiskAuditRecord(int schemaVersion, String eventType, LocalDateTime failedAt, JsonNode payload) {
        this.schemaVersion = schemaVersion;
        this.eventType = eventType;
        this.failedAt = failedAt;
        this.payload = payload;
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(int schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public LocalDateTime getFailedAt() {
        return failedAt;
    }

    public void setFailedAt(LocalDateTime failedAt) {
        this.failedAt = failedAt;
    }

    public JsonNode getPayload() {
        return payload;
    }

    public void setPayload(JsonNode payload) {
        this.payload = payload;
    }
}
