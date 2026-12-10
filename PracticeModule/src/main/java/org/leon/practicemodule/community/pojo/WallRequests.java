package org.leon.practicemodule.community.pojo;

/** 无限画布留言墙模块请求体定义。 */
public final class WallRequests {

    private WallRequests() {
    }

    public record CreateNoteReq(
            String content,
            String color,
            Integer posX,
            Integer posY,
            Boolean anonymous,
            String anonymousName,
            String cardStyle
    ) {
    }

    public record MoveNoteReq(
            Integer posX,
            Integer posY
    ) {
    }

    public record CreateReplyReq(
            String content,
            Long replyToReplyId
    ) {
    }

    public record ReportNoteReq(
            String reason
    ) {
    }

    public record ToggleFeaturedReq(
            Boolean featured,
            String cardStyle
    ) {
    }
}
