package org.leon.practicemodule.community.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * 班级排行榜批量聚合 Mapper（零 N+1）：
 * 一次按 user_id GROUP BY 汇总全部班级成员在指定时间窗内的刷题时长、OJ 提交、班级练习与学习打卡。
 */
@Mapper
public interface CommunityLeaderboardMapper {

    record AnswerAggRow(
            Long userId,
            long totalCount,
            long correctCount,
            long recordedDurationMs,
            long untimedCount
    ) {
    }

    record OjAggRow(
            Long userId,
            long submitCount,
            long acceptedCount,
            long solvedProblems
    ) {
    }

    record AssignmentSubAggRow(
            Long userId,
            int doneCount,
            long totalDurationSeconds,
            long extraDurationSeconds
    ) {
    }

    record StudySessionAggRow(
            Long userId,
            int sessionCount,
            long durationSeconds
    ) {
    }

    @Select("<script>SELECT user_id AS userId,"
            + " COUNT(*) AS totalCount,"
            + " COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END), 0) AS correctCount,"
            + " COALESCE(SUM(CASE WHEN duration_ms > 0 THEN LEAST(duration_ms, 600000) ELSE 0 END), 0) AS recordedDurationMs,"
            + " COALESCE(SUM(CASE WHEN duration_ms IS NULL OR duration_ms &lt;= 0 THEN 1 ELSE 0 END), 0) AS untimedCount"
            + " FROM qb_user_answer_record"
            + " WHERE user_id IN"
            + " <foreach collection='userIds' item='u' open='(' separator=',' close=')'>#{u}</foreach>"
            + " <if test='since != null'>AND created_at &gt;= #{since}</if>"
            + " GROUP BY user_id</script>")
    List<AnswerAggRow> aggregateAnswers(@Param("userIds") Collection<Long> userIds,
                                        @Param("since") Date since);

    @Select("<script>SELECT user_id AS userId,"
            + " COUNT(*) AS submitCount,"
            + " COALESCE(SUM(CASE WHEN status = 'AC' THEN 1 ELSE 0 END), 0) AS acceptedCount,"
            + " COUNT(DISTINCT CASE WHEN status = 'AC' THEN problem_id ELSE NULL END) AS solvedProblems"
            + " FROM oj_submission"
            + " WHERE user_id IN"
            + " <foreach collection='userIds' item='u' open='(' separator=',' close=')'>#{u}</foreach>"
            + " <if test='since != null'>AND create_time &gt;= #{since}</if>"
            + " GROUP BY user_id</script>")
    List<OjAggRow> aggregateOj(@Param("userIds") Collection<Long> userIds,
                               @Param("since") Date since);

    @Select("<script>SELECT user_id AS userId,"
            + " COUNT(*) AS doneCount,"
            + " COALESCE(SUM(duration_seconds), 0) AS totalDurationSeconds,"
            + " COALESCE(SUM(extra_duration_seconds), 0) AS extraDurationSeconds"
            + " FROM cm_assignment_submission"
            + " WHERE class_id = #{classId} AND user_id IN"
            + " <foreach collection='userIds' item='u' open='(' separator=',' close=')'>#{u}</foreach>"
            + " <if test='since != null'>AND submitted_at &gt;= #{since}</if>"
            + " GROUP BY user_id</script>")
    List<AssignmentSubAggRow> aggregateClassAssignments(@Param("classId") Long classId,
                                                        @Param("userIds") Collection<Long> userIds,
                                                        @Param("since") Date since);

    @Select("<script>SELECT user_id AS userId,"
            + " COUNT(*) AS sessionCount,"
            + " COALESCE(SUM(duration_seconds), 0) AS durationSeconds"
            + " FROM cm_study_session"
            + " WHERE user_id IN"
            + " <foreach collection='userIds' item='u' open='(' separator=',' close=')'>#{u}</foreach>"
            + " <if test='since != null'>AND created_at &gt;= #{since}</if>"
            + " GROUP BY user_id</script>")
    List<StudySessionAggRow> aggregateStudySessions(@Param("userIds") Collection<Long> userIds,
                                                    @Param("since") Date since);
}
