package org.leon.practicemodule.community.pojo;

import java.util.List;

/** 圈子与班级协作模块的全部请求体定义。 */
public final class CommunityRequests {

    private CommunityRequests() {
    }

    public record CreateClassReq(
            String name,
            String description,
            String coverTone,
            Boolean isPublic
    ) {
    }

    public record JoinClassReq(
            String inviteCode,
            Long classId
    ) {
    }

    public record UpdateMemberRoleReq(
            String role
    ) {
    }

    public record OptionInput(
            String optionKey,
            String content
    ) {
    }

    public record CustomQuestionInput(
            Integer type,
            String title,
            List<OptionInput> options,
            String answerJson,
            String analysis,
            Integer difficulty,
            Integer score
    ) {
    }

    public record CreateAssignmentReq(
            String title,
            String description,
            Long subjectId,
            Long deadlineAt,
            List<Long> questionIds,
            List<CustomQuestionInput> customQuestions
    ) {
    }

    public record UpdateAssignmentStatusReq(
            String status
    ) {
    }

    public record AnswerEntryInput(
            Long questionId,
            String userAnswerJson
    ) {
    }

    public record SubmitAssignmentReq(
            List<AnswerEntryInput> answers,
            Integer durationSeconds
    ) {
    }

    public record StudyCheckinReq(
            Long classId,
            Integer durationSeconds,
            String topic
    ) {
    }

    public record CreatePostReq(
            String content,
            Long classId,
            String visibility,
            List<String> images,
            List<String> tags
    ) {
    }

    public record CreateCommentReq(
            String content,
            Long replyToCommentId
    ) {
    }
}
