package org.leon.loggingmodule.storage.disk;

/**
 * 本地磁盘持久化模式。
 */
public enum DiskMode {
    /** 仅在写库失败、内存队列溢出或停机写库失败时落盘兜底 */
    FALLBACK,
    /** 每次刷盘同步追加一份本地 JSONL 文件（双写/离线归档，不触发自动重放） */
    ALWAYS
}
