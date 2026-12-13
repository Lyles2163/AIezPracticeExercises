package org.leon.practicemodule.share.pojo.vo;

import java.io.Serializable;
import java.util.List;

/** 统一共享与管理员审核中心响应 VO 集合。 */
public final class ShareVOs {

    private ShareVOs() {
    }

    public record ShareStatusVO(
            String resourceType,
            Long resourceId,
            Long ownerId,
            String shareStatus,
            String submitNote,
            Long reviewerId,
            String reviewNote,
            Long submittedAt,
            Long reviewedAt
    ) implements Serializable {
    }

    public record ShareReviewLogVO(
            Long id,
            String resourceType,
            Long resourceId,
            Long operatorId,
            String operatorName,
            String action,
            String fromStatus,
            String toStatus,
            String note,
            Long createdAt
    ) implements Serializable {
    }

    public record ShareReviewSummaryVO(
            long pendingTotal,
            long pendingSubjects,
            long pendingOjProblems,
            long approvedTotal,
            long rejectedTotal
    ) implements Serializable {
    }

    public record ShareRequestItemVO(
            Long shareId,
            String resourceType,
            Long resourceId,
            String title,
            String description,
            Integer resourceStatus,
            Long ownerId,
            String ownerName,
            String ownerAvatarUrl,
            String shareStatus,
            String submitNote,
            Long reviewerId,
            String reviewerName,
            String reviewNote,
            Long submittedAt,
            Long reviewedAt,
            /** SUBJECT 为启用题数，OJ_PROBLEM 为总测试用例数 */
            long itemCount,
            /** OJ_PROBLEM 难度（1-3），SUBJECT 为 null */
            Integer difficulty,
            /** OJ_PROBLEM 示例用例数，SUBJECT 为 null */
            Long sampleCount
    ) implements Serializable {
    }

    public record ShareOjTestcaseVO(
            Long id,
            Integer seq,
            String inputData,
            String expectedOutput,
            boolean sample
    ) implements Serializable {
    }

    public record ShareOjPreviewVO(
            Long id,
            Long subjectId,
            String title,
            String description,
            String templateCode,
            Integer difficulty,
            Integer timeLimitMs,
            Integer memoryLimitMb,
            Integer status,
            List<ShareOjTestcaseVO> testcases
    ) implements Serializable {
    }

    public record ShareQuestionOptionVO(
            String optionKey,
            String content,
            boolean correct
    ) implements Serializable {
    }

    public record ShareQuestionPreviewVO(
            Long questionId,
            Integer type,
            String typeName,
            String title,
            List<ShareQuestionOptionVO> options,
            String answerJson,
            String analysis,
            Integer difficulty,
            List<String> tags,
            Integer status
    ) implements Serializable {
    }

    public record ShareSubjectPreviewVO(
            Long id,
            String name,
            String description,
            Integer status,
            long totalQuestions,
            long enabledQuestions,
            long questionPageNum,
            long questionPageSize,
            long questionPages,
            List<ShareQuestionPreviewVO> questions
    ) implements Serializable {
    }

    public record ShareRequestDetailVO(
            ShareRequestItemVO summary,
            ShareOjPreviewVO ojPreview,
            ShareSubjectPreviewVO subjectPreview,
            List<ShareReviewLogVO> logs
    ) implements Serializable {
    }
}
