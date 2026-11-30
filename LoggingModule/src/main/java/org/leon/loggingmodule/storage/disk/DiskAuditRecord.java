package org.leon.loggingmodule.storage.disk;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * JSONL 磁盘文件单行包装结构。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DiskAuditRecord {

    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String TYPE_API = "API";
    public static final String TYPE_AI = "AI";
    public static final String TYPE_BIZ = "BIZ";

    private int schemaVersion;
    private String eventType;
    private LocalDateTime failedAt;
    private JsonNode payload;
}
