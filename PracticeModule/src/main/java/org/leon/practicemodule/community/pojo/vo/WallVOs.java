package org.leon.practicemodule.community.pojo.vo;

import java.util.List;

/** 无限画布留言墙模块响应视图对象。 */
public final class WallVOs {

    private WallVOs() {
    }

    public record WallNoteVO(
            Long id,
            Long authorId,
            String authorName,
            String authorAvatarUrl,
            boolean anonymous,
            String content,
            String color,
            int posX,
            int posY,
            double rotation,
            String cardStyle,
            boolean featured,
            int likeCount,
            boolean likedByMe,
            int replyCount,
            boolean reportedByMe,
            boolean canMove,
            boolean canDelete,
            Long createdAt
    ) {
    }

    public record WallOverviewVO(
            List<WallNoteVO> notes,
            int totalCount,
            List<Long> featuredIds,
            boolean isAdmin
    ) {
    }

    public record WallLikeVO(
            Long noteId,
            boolean liked,
            int likeCount
    ) {
    }

    public record WallReplyVO(
            Long id,
            Long noteId,
            Long authorId,
            String authorName,
            String authorAvatarUrl,
            Long replyToReplyId,
            Long replyToUserId,
            String replyToUserName,
            String content,
            boolean canDelete,
            Long createdAt
    ) {
    }

    public record WallReportVO(
            Long noteId,
            boolean reported,
            int reportCount
    ) {
    }
}
