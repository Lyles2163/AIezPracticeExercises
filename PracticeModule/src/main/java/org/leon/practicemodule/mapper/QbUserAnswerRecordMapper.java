package org.leon.practicemodule.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.practicemodule.pojo.QbUserAnswerRecord;

import java.util.Collection;
import java.util.List;

@Mapper
public interface QbUserAnswerRecordMapper extends BaseMapper<QbUserAnswerRecord> {

    /**
     * 简答自评的幂等闸门：只有"待自评"（is_correct = -1）的行能被改写一次。
     * 返回 0 表示已自评过（或不是这个用户的行）——统计与错题本据此不再联动。
     */
    @Update("UPDATE qb_user_answer_record SET is_correct = #{isCorrect} "
            + "WHERE id = #{recordId} AND user_id = #{userId} AND is_correct = -1")
    int judgeIfPending(@Param("recordId") Long recordId,
                       @Param("userId") Long userId,
                       @Param("isCorrect") int isCorrect);

    /**
     * 一批题各自的最近一次作答：一题一行，取 MAX(id)。
     * 用 id 不用 created_at——实测该表同秒并发写入无法靠时间区分，而 id 是 AUTO_INCREMENT。
     * 不带 mode 过滤（与断点 SQL 的差别是刻意的，见段 3 裁定二）：answerStatus 的语义是
     * "我最近一次对这道题的作答"，考试作答同样是真作答；是否可自评另由 AnswerStatus 判。
     */
    @Select("<script>SELECT r.id AS recordId, r.question_id AS questionId, "
            + "r.user_answer_json AS userAnswerJson, r.is_correct AS isCorrect, r.answer_mode AS answerMode "
            + "FROM qb_user_answer_record r "
            + "JOIN (SELECT question_id, MAX(id) AS mid FROM qb_user_answer_record "
            + "WHERE user_id = #{userId} AND question_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY question_id) t ON t.mid = r.id</script>")
    List<LatestAnswerRow> selectLatestByQuestions(@Param("userId") Long userId,
                                                  @Param("ids") Collection<Long> ids);

    /** 刷题水位之后的最近一次作答：与 selectLatestByQuestions 同口径，仅过滤 id > afterRecordId */
    @Select("<script>SELECT r.id AS recordId, r.question_id AS questionId, "
            + "r.user_answer_json AS userAnswerJson, r.is_correct AS isCorrect, r.answer_mode AS answerMode "
            + "FROM qb_user_answer_record r "
            + "JOIN (SELECT question_id, MAX(id) AS mid FROM qb_user_answer_record "
            + "WHERE user_id = #{userId} AND id &gt; #{afterRecordId} AND question_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY question_id) t ON t.mid = r.id</script>")
    List<LatestAnswerRow> selectLatestByQuestionsAfter(@Param("userId") Long userId,
                                                       @Param("ids") Collection<Long> ids,
                                                       @Param("afterRecordId") Long afterRecordId);

    /** 当前用户在该科目下的最大作答记录 ID（无记录回 0），用作无损重置水位 */
    @Select("SELECT COALESCE(MAX(id), 0) FROM qb_user_answer_record "
            + "WHERE user_id = #{userId} AND subject_id = #{subjectId}")
    Long selectMaxIdByUserAndSubject(@Param("userId") Long userId,
                                     @Param("subjectId") Long subjectId);

    /**
     * 一批 attempt 各自展开出的答题行数（= 终态作答的已答题数，段 4 裁定三的后半边）。
     *
     * <p>它挂在记录表的 mapper 上而不是 attempt 的 mapper 上：本模块的纪律是
     * "一个 mapper 管一张表"（{@code QbQuestionMapper.selectPositions} 也只查自己的表），
     * 查哪张表就归谁。段 4 只有读，段 5 的交卷展开才产生这些行。
     */
    @Select("<script>SELECT r.attempt_id AS attemptId, COUNT(*) AS answeredCount"
            + " FROM qb_user_answer_record r WHERE r.user_id = #{userId}"
            + " AND r.attempt_id IN"
            + " <foreach collection='attemptIds' item='a' open='(' separator=',' close=')'>#{a}</foreach>"
            + " GROUP BY r.attempt_id</script>")
    List<AttemptRecordCountRow> countByAttempts(@Param("userId") Long userId,
                                                @Param("attemptIds") Collection<Long> attemptIds);

    /**
     * 一次 attempt 展开出的全部答题行（终态重建成绩单的唯一真相源，{@code answered_json} 此时已是 NULL）。
     *
     * <p>按 {@code r.id} 排序：一次交卷一题只落一行（{@code ExamFinalizer.expandRecords} 逐题 insert），
     * 所以插入顺序就是卷面顺序，不需要再 join 卷面结构去排序。
     * <p>没有 {@code <script>}：这条没有动态片段，包一层只会让下一个人以为里面有。
     */
    @Select("SELECT r.question_id AS questionId, r.user_answer_json AS userAnswerJson,"
            + " r.is_correct AS isCorrect, r.duration_ms AS durationMs"
            + " FROM qb_user_answer_record r"
            + " WHERE r.user_id = #{userId} AND r.attempt_id = #{attemptId}"
            + " ORDER BY r.id")
    List<AttemptRecordRow> selectByAttempt(@Param("userId") Long userId,
                                           @Param("attemptId") Long attemptId);

    /**
     * 按日汇总当前用户的全部答题记录与用时（单题用时封顶 10 分钟防止挂机脏数据拉爆时长）。
     */
    @Select("SELECT DATE_FORMAT(created_at, '%Y-%m-%d') AS day,"
            + " COUNT(*) AS totalCount,"
            + " COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END), 0) AS correctCount,"
            + " COALESCE(SUM(CASE WHEN duration_ms > 0 THEN LEAST(duration_ms, 600000) ELSE 0 END), 0) AS recordedDurationMs,"
            + " COALESCE(SUM(CASE WHEN duration_ms IS NULL OR duration_ms <= 0 THEN 1 ELSE 0 END), 0) AS untimedCount"
            + " FROM qb_user_answer_record"
            + " WHERE user_id = #{userId}"
            + " GROUP BY DATE_FORMAT(created_at, '%Y-%m-%d')"
            + " ORDER BY day ASC")
    List<DailyRecordAggRow> selectDailyAggByUser(@Param("userId") Long userId);
}