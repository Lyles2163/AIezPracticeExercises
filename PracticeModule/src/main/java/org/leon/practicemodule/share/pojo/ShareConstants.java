package org.leon.practicemodule.share.pojo;

import java.util.Locale;

/** 题库与编程题统一共享审核常量。 */
public final class ShareConstants {

    public static final String TYPE_SUBJECT = "SUBJECT";
    public static final String TYPE_OJ_PROBLEM = "OJ_PROBLEM";

    public static final String STATUS_PRIVATE = "PRIVATE";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";

    public static final String ACTION_SUBMIT = "SUBMIT";
    public static final String ACTION_APPROVE = "APPROVE";
    public static final String ACTION_REJECT = "REJECT";
    public static final String ACTION_WITHDRAW = "WITHDRAW";
    public static final String ACTION_FORCE_UNSHARE = "FORCE_UNSHARE";
    public static final String ACTION_AUTO_RESET_ON_EDIT = "AUTO_RESET_ON_EDIT";

    private ShareConstants() {
    }

    public static String normalizeResourceType(String raw) {
        if (raw == null) return null;
        String up = raw.trim().toUpperCase(Locale.ROOT);
        if (TYPE_SUBJECT.equals(up) || TYPE_OJ_PROBLEM.equals(up)) {
            return up;
        }
        return null;
    }

    public static String normalizeStatusFilter(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String up = raw.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(up)) return null;
        if (STATUS_PRIVATE.equals(up) || STATUS_PENDING.equals(up)
                || STATUS_APPROVED.equals(up) || STATUS_REJECTED.equals(up)) {
            return up;
        }
        return null;
    }
}
