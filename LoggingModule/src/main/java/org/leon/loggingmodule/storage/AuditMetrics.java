package org.leon.loggingmodule.storage;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 审计模块运维计数器（设计文档 §9）：
 * - logging.audit.events.received
 * - logging.audit.events.dropped
 * - logging.audit.events.persisted
 * - logging.audit.events.failed
 */
public class AuditMetrics {

    private final AtomicLong received = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong persisted = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong diskWritten = new AtomicLong();
    private final AtomicLong diskFailed = new AtomicLong();
    private final AtomicLong diskReplayed = new AtomicLong();

    public void incReceived() {
        received.incrementAndGet();
    }

    public void incDropped() {
        dropped.incrementAndGet();
    }

    public void addPersisted(long count) {
        persisted.addAndGet(count);
    }

    public void addFailed(long count) {
        failed.addAndGet(count);
    }

    public void addDiskWritten(long count) {
        diskWritten.addAndGet(count);
    }

    public void addDiskFailed(long count) {
        diskFailed.addAndGet(count);
    }

    public void addDiskReplayed(long count) {
        diskReplayed.addAndGet(count);
    }

    public long getReceived() {
        return received.get();
    }

    public long getDropped() {
        return dropped.get();
    }

    public long getPersisted() {
        return persisted.get();
    }

    public long getFailed() {
        return failed.get();
    }

    public long getDiskWritten() {
        return diskWritten.get();
    }

    public long getDiskFailed() {
        return diskFailed.get();
    }

    public long getDiskReplayed() {
        return diskReplayed.get();
    }

    public String summary() {
        return "received=" + received.get()
                + ", dropped=" + dropped.get()
                + ", persisted=" + persisted.get()
                + ", failed=" + failed.get()
                + ", diskWritten=" + diskWritten.get()
                + ", diskFailed=" + diskFailed.get()
                + ", diskReplayed=" + diskReplayed.get();
    }
}
