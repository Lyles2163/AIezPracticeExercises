package org.leon.practicemodule.graph.pojo;

import java.util.List;

/** 知识图谱请求体定义。 */
public final class GraphRequests {

    private GraphRequests() {
    }

    public record UpdateStatusReq(
            /** LEARNING / QUIZ_PENDING / MASTERED / RESET */
            String status
    ) {
    }

    public record SaveNoteReq(
            String personalNote
    ) {
    }

    public record QuizAnswerItem(
            int index,
            String answer
    ) {
    }

    public record SubmitQuizReq(
            List<QuizAnswerItem> answers
    ) {
    }

    public record CreateNodeReq(
            Integer chapterNo,
            String title,
            String summary,
            String nodeType,
            String importance,
            Integer difficulty,
            List<String> formulas,
            List<String> pitfalls,
            List<Long> prereqNodeIds
    ) {
    }
}
