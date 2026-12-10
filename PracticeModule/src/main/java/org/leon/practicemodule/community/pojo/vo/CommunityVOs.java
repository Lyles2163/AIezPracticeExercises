package org.leon.practicemodule.community.pojo.vo;

import java.util.List;

/** 圈子与班级协作模块的全部响应视图对象。 */
public final class CommunityVOs {

    private CommunityVOs() {
    }

    public record UserBriefVO(
            Long userId,
            String username,
            String displayName,
            String avatarUrl,
            String systemRole
    ) {
    }

    public record ClassCardVO(
            Long id,
            String name,
            String description,
            String inviteCode,
            String coverTone,
            boolean isPublic,
            Long teacherId,
            String teacherName,
            String teacherAvatarUrl,
            int memberCount,
            int assignmentCount,
            String myRole,
            boolean joined,
            Long createdAt
    ) {
    }

    public record ClassesOverviewVO(
            List<ClassCardVO> myClasses,
            List<ClassCardVO> discoverClasses
    ) {
    }

    public record ClassMemberVO(
            Long userId,
            String username,
            String displayName,
            String avatarUrl,
            String role,
            long drillDurationSeconds,
            long studyDurationSeconds,
            long answeredCount,
            double accuracyRate,
            String badgeTier,
            Long joinedAt
    ) {
    }

    public record ClassDetailVO(
            ClassCardVO info,
            List<ClassMemberVO> members,
            long weekClassDrillSeconds,
            long weekClassStudySeconds
    ) {
    }

    public record QuestionOptionVO(
            String optionKey,
            String content
    ) {
    }

    public record QuestionBankPickVO(
            Long id,
            Long subjectId,
            String subjectName,
            int type,
            String title,
            int difficulty,
            List<QuestionOptionVO> options
    ) {
    }

    public record AssignmentSummaryVO(
            Long id,
            Long classId,
            String title,
            String description,
            Long subjectId,
            String subjectName,
            String teacherName,
            String status,
            int questionCount,
            int submittedCount,
            int memberCount,
            Long deadlineAt,
            Long createdAt,
            boolean mySubmitted,
            Integer myCorrectCount,
            Integer myEarnedScore,
            Integer myMaxScore,
            Integer myDurationSeconds
    ) {
    }

    public record AssignmentQuestionVO(
            Long id,
            Long sourceQuestionId,
            int type,
            String title,
            List<QuestionOptionVO> options,
            int difficulty,
            int score,
            int sortOrder,
            /** 未交卷学生不暴露答案与解析；已交卷或本班老师可见 */
            String answerJson,
            String analysis,
            String myAnswerJson,
            Boolean myCorrect,
            Boolean needSelfJudge,
            Integer myEarnedScore
    ) {
    }

    public record AssignmentSubmissionRowVO(
            Long userId,
            String displayName,
            String avatarUrl,
            int correctCount,
            int totalQuestions,
            int earnedScore,
            int maxScore,
            double accuracyRate,
            int durationSeconds,
            Long submittedAt
    ) {
    }

    public record AssignmentDetailVO(
            AssignmentSummaryVO summary,
            boolean canManage,
            List<AssignmentQuestionVO> questions,
            List<AssignmentSubmissionRowVO> submissions
    ) {
    }

    public record GradedQuestionVO(
            Long questionId,
            String userAnswerJson,
            String correctAnswerJson,
            String analysis,
            Boolean isCorrect,
            boolean needSelfJudge,
            int earnedScore,
            int maxScore
    ) {
    }

    public record SubmitAssignmentVO(
            Long assignmentId,
            int totalQuestions,
            int correctCount,
            int earnedScore,
            int maxScore,
            double accuracyRate,
            int durationSeconds,
            List<GradedQuestionVO> items
    ) {
    }

    public record LeaderboardEntryVO(
            int rank,
            Long userId,
            String username,
            String displayName,
            String avatarUrl,
            String classRole,
            String badgeTier,
            int level,
            long drillDurationSeconds,
            long studyDurationSeconds,
            long answeredCount,
            long correctCount,
            double accuracyRate,
            long ojSolvedCount,
            int assignmentDoneCount,
            int studySessionCount,
            boolean isMe
    ) {
    }

    public record LeaderboardVO(
            Long classId,
            String metric,
            String period,
            Integer myRank,
            int totalMembers,
            long totalDrillDurationSeconds,
            long totalStudyDurationSeconds,
            List<LeaderboardEntryVO> entries
    ) {
    }

    public record StudyCheckinVO(
            Long id,
            Long classId,
            int durationSeconds,
            String topic,
            Long createdAt
    ) {
    }

    public record PostLikerVO(
            Long userId,
            String displayName
    ) {
    }

    public record PostCommentVO(
            Long id,
            Long postId,
            Long authorId,
            String authorName,
            String authorAvatarUrl,
            Long replyToCommentId,
            Long replyToUserId,
            String replyToUserName,
            String content,
            boolean canDelete,
            Long createdAt
    ) {
    }

    public record PostVO(
            Long id,
            Long authorId,
            String authorName,
            String authorAvatarUrl,
            String authorRoleTag,
            Long classId,
            String className,
            String visibility,
            String content,
            List<String> images,
            List<String> tags,
            int likeCount,
            boolean likedByMe,
            List<PostLikerVO> likers,
            int commentCount,
            List<PostCommentVO> comments,
            boolean canDelete,
            Long createdAt
    ) {
    }

    public record PostFeedVO(
            List<PostVO> items,
            Long nextCursor,
            boolean hasMore
    ) {
    }

    public record LikeToggleVO(
            Long postId,
            boolean liked,
            int likeCount,
            List<PostLikerVO> likers
    ) {
    }

    public record MediaUploadVO(
            String url
    ) {
    }
}
