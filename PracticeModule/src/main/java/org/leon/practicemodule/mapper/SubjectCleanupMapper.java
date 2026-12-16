package org.leon.practicemodule.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 题库级联删除专用清理 Mapper：一次性清掉科目下的题目、选项、套卷、导入批次以及全站用户关联的作答/错题/收藏/统计/考试记录，
 * 避免删除题库后留下孤儿记录。
 */
@Mapper
public interface SubjectCleanupMapper {

    @Select("SELECT id FROM qb_question WHERE subject_id = #{subjectId}")
    List<Long> selectQuestionIdsBySubject(@Param("subjectId") Long subjectId);

    @Select("SELECT COUNT(*) FROM qb_paper WHERE subject_id = #{subjectId}")
    long countPapersBySubject(@Param("subjectId") Long subjectId);

    @Select("SELECT id FROM qb_import_batch WHERE subject_id = #{subjectId}")
    List<Long> selectBatchIdsBySubject(@Param("subjectId") Long subjectId);

    @Delete("<script>DELETE FROM qb_import_batch_item WHERE batch_id IN "
            + "<foreach collection='batchIds' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    int deleteBatchItemsByBatchIds(@Param("batchIds") Collection<Long> batchIds);

    @Delete("<script>DELETE FROM qb_import_batch_item WHERE question_id IN "
            + "<foreach collection='questionIds' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    int deleteBatchItemsByQuestionIds(@Param("questionIds") Collection<Long> questionIds);

    @Delete("DELETE FROM qb_import_batch WHERE subject_id = #{subjectId}")
    int deleteBatchesBySubject(@Param("subjectId") Long subjectId);

    @Delete("DELETE FROM qb_paper WHERE subject_id = #{subjectId}")
    int deletePapersBySubject(@Param("subjectId") Long subjectId);

    @Delete("<script>DELETE FROM qb_question_option WHERE question_id IN "
            + "<foreach collection='questionIds' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    int deleteOptionsByQuestionIds(@Param("questionIds") Collection<Long> questionIds);

    @Delete("<script>DELETE FROM qb_question WHERE id IN "
            + "<foreach collection='questionIds' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    int deleteQuestionsByIds(@Param("questionIds") Collection<Long> questionIds);

    @Delete("DELETE FROM qb_user_answer_record WHERE subject_id = #{subjectId}")
    int deleteAnswerRecordsBySubject(@Param("subjectId") Long subjectId);

    @Delete("DELETE FROM qb_user_wrong WHERE subject_id = #{subjectId}")
    int deleteWrongsBySubject(@Param("subjectId") Long subjectId);

    @Delete("DELETE FROM qb_user_favorite WHERE subject_id = #{subjectId}")
    int deleteFavoritesBySubject(@Param("subjectId") Long subjectId);

    @Delete("DELETE FROM qb_user_subject_stat WHERE subject_id = #{subjectId}")
    int deleteSubjectStatsBySubject(@Param("subjectId") Long subjectId);

    @Delete("DELETE FROM qb_exam_attempt WHERE subject_id = #{subjectId}")
    int deleteExamAttemptsBySubject(@Param("subjectId") Long subjectId);
}
