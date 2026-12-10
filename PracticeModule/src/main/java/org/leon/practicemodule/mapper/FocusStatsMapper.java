package org.leon.practicemodule.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmStudySession;

import java.util.Date;
import java.util.List;

/**
 * 个人中心「专注时长分布」跨数据源聚合查询：
 * 合并自主专注打卡 (cm_study_session)、按科目刷题时长 (qb_user_answer_record)、
 * 编程题 OJ (oj_submission) 与班级自编练习 (cm_assignment_submission)。
 */
@Mapper
public interface FocusStatsMapper {

    record SubjectDrillRow(
            Long subjectId,
            String subjectName,
            long answerCount,
            long recordedDurationMs,
            long untimedCount,
            Date latestAt
    ) {
    }

    record OjRangeRow(
            long submitCount,
            Date latestAt
    ) {
    }

    record AssignmentRangeRow(
            long subCount,
            long extraDurationSeconds,
            Date latestAt
    ) {
    }

    @Select("SELECT * FROM cm_study_session "
            + "WHERE user_id = #{userId} AND created_at >= #{startDt} AND created_at < #{endDt} "
            + "ORDER BY created_at DESC, id DESC")
    List<CmStudySession> selectStudySessions(@Param("userId") Long userId,
                                             @Param("startDt") Date startDt,
                                             @Param("endDt") Date endDt);

    @Select("SELECT r.subject_id AS subjectId, "
            + "COALESCE(s.name, CONCAT('科目#', r.subject_id)) AS subjectName, "
            + "COUNT(*) AS answerCount, "
            + "COALESCE(SUM(CASE WHEN r.duration_ms > 0 THEN LEAST(r.duration_ms, 600000) ELSE 0 END), 0) AS recordedDurationMs, "
            + "COALESCE(SUM(CASE WHEN r.duration_ms IS NULL OR r.duration_ms <= 0 THEN 1 ELSE 0 END), 0) AS untimedCount, "
            + "MAX(r.created_at) AS latestAt "
            + "FROM qb_user_answer_record r "
            + "LEFT JOIN qb_subject s ON s.id = r.subject_id "
            + "WHERE r.user_id = #{userId} AND r.created_at >= #{startDt} AND r.created_at < #{endDt} "
            + "GROUP BY r.subject_id, s.name")
    List<SubjectDrillRow> aggregateDrillBySubject(@Param("userId") Long userId,
                                                  @Param("startDt") Date startDt,
                                                  @Param("endDt") Date endDt);

    @Select("SELECT COUNT(*) AS submitCount, MAX(create_time) AS latestAt "
            + "FROM oj_submission "
            + "WHERE user_id = #{userId} AND create_time >= #{startDt} AND create_time < #{endDt}")
    OjRangeRow aggregateOj(@Param("userId") Long userId,
                           @Param("startDt") Date startDt,
                           @Param("endDt") Date endDt);

    @Select("SELECT COUNT(*) AS subCount, "
            + "COALESCE(SUM(extra_duration_seconds), 0) AS extraDurationSeconds, "
            + "MAX(submitted_at) AS latestAt "
            + "FROM cm_assignment_submission "
            + "WHERE user_id = #{userId} AND extra_duration_seconds > 0 "
            + "AND submitted_at >= #{startDt} AND submitted_at < #{endDt}")
    AssignmentRangeRow aggregateAssignmentExtra(@Param("userId") Long userId,
                                                @Param("startDt") Date startDt,
                                                @Param("endDt") Date endDt);
}
