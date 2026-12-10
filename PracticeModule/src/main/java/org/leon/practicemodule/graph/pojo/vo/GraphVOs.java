package org.leon.practicemodule.graph.pojo.vo;

import java.util.List;

/** 知识图谱响应视图对象（对齐 ExamCraft 5 状态 + 树状/力引导/列表视图）。 */
public final class GraphVOs {

    private GraphVOs() {
    }

    public record QuizQuestionVO(
            int index,
            String stem,
            List<String> options,
            /** 仅在测验提交判分响应里返回，常规图谱列表不下发答案防泄题 */
            String answer,
            String explanation
    ) {
    }

    public record CourseSummaryVO(
            Long id,
            String courseKey,
            String title,
            String subtitle,
            String accentColor,
            String subjectHint,
            int chapterCount,
            int totalNodes,
            int masteredNodes
    ) {
    }

    public record ChapterSummaryVO(
            int chapterNo,
            String title,
            String description,
            int nodeCount,
            int edgeCount,
            int masteredCount
    ) {
    }

    public record GraphNodeVO(
            Long id,
            int chapterNo,
            String nodeKey,
            String title,
            String summary,
            String nodeType,
            String importance,
            int difficulty,
            /** LOCKED / AVAILABLE / LEARNING / QUIZ_PENDING / MASTERED */
            String status,
            List<String> formulas,
            List<String> pitfalls,
            List<QuizQuestionVO> quizQuestions,
            int quizBestScore,
            int quizAttempts,
            String personalNote,
            List<Long> prereqIds,
            List<Long> nextIds,
            boolean starter,
            boolean custom,
            Long masteredAt
    ) {
    }

    public record GraphEdgeVO(
            Long id,
            Long fromNodeId,
            Long toNodeId,
            /** PREREQUISITE / RELATED */
            String relationType,
            String label
    ) {
    }

    public record StatusCountsVO(
            int locked,
            int available,
            int learning,
            int quizPending,
            int mastered
    ) {
    }

    public record CourseGraphVO(
            CourseSummaryVO course,
            List<ChapterSummaryVO> chapters,
            int activeChapterNo,
            String activeChapterTitle,
            int nodeCount,
            int edgeCount,
            StatusCountsVO statusCounts,
            List<Long> starterNodeIds,
            List<GraphNodeVO> nodes,
            List<GraphEdgeVO> edges
    ) {
    }

    public record StatusUpdateVO(
            Long nodeId,
            String status,
            List<Long> newlyUnlockedNodeIds
    ) {
    }

    public record QuizResultItemVO(
            int index,
            String userAnswer,
            String correctAnswer,
            boolean correct,
            String explanation
    ) {
    }

    public record QuizSubmitVO(
            Long nodeId,
            int totalQuestions,
            int correctCount,
            int score,
            boolean passed,
            String newStatus,
            List<Long> newlyUnlockedNodeIds,
            List<QuizResultItemVO> items
    ) {
    }
}
