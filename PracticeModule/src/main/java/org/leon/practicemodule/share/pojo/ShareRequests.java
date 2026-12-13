package org.leon.practicemodule.share.pojo;

import lombok.Data;

/** 共享申请与管理员审核请求体集合。 */
public final class ShareRequests {

    private ShareRequests() {
    }

    @Data
    public static class SubmitShareReq {
        private String resourceType;
        private Long resourceId;
        private String note;
    }

    @Data
    public static class WithdrawShareReq {
        private String resourceType;
        private Long resourceId;
    }

    @Data
    public static class AdminReviewDecisionReq {
        private String resourceType;
        private Long resourceId;
        private String note;
    }
}
