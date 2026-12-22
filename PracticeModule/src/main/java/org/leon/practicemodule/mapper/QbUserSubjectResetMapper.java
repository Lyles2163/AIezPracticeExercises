package org.leon.practicemodule.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 科目刷题无损重置水位 Mapper。
 * 记录 (user_id, subject_id) 最近一次重置时的 qb_user_answer_record.id 水位：
 * 刷题读链路仅把 id > reset_after_record_id 的作答计入当前轮进度，历史流水原样保留。
 */
@Mapper
public interface QbUserSubjectResetMapper {

    record SubjectResetRow(Long resetAfterRecordId, Integer resetCount) {
    }

    @Update("CREATE TABLE IF NOT EXISTS `qb_user_subject_reset` ("
            + "`id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,"
            + "`user_id` BIGINT UNSIGNED NOT NULL,"
            + "`subject_id` BIGINT UNSIGNED NOT NULL,"
            + "`reset_after_record_id` BIGINT UNSIGNED NOT NULL DEFAULT 0,"
            + "`reset_count` INT UNSIGNED NOT NULL DEFAULT 0,"
            + "`created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "`updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (`id`),"
            + "UNIQUE KEY `uk_user_subject` (`user_id`, `subject_id`),"
            + "KEY `idx_subject` (`subject_id`)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureResetTable();

    @Select("SELECT reset_after_record_id FROM qb_user_subject_reset "
            + "WHERE user_id = #{userId} AND subject_id = #{subjectId}")
    Long selectWatermark(@Param("userId") Long userId, @Param("subjectId") Long subjectId);

    @Select("SELECT reset_after_record_id AS resetAfterRecordId, reset_count AS resetCount "
            + "FROM qb_user_subject_reset WHERE user_id = #{userId} AND subject_id = #{subjectId}")
    SubjectResetRow selectResetRow(@Param("userId") Long userId, @Param("subjectId") Long subjectId);

    /** 原子推进水位：GREATEST 保证并发重置时水位单调不回退 */
    @Insert("INSERT INTO qb_user_subject_reset "
            + "(user_id, subject_id, reset_after_record_id, reset_count, created_at, updated_at) "
            + "VALUES (#{userId}, #{subjectId}, #{watermark}, 1, NOW(), NOW()) "
            + "ON DUPLICATE KEY UPDATE "
            + "reset_after_record_id = GREATEST(reset_after_record_id, #{watermark}), "
            + "reset_count = reset_count + 1, updated_at = NOW()")
    int upsertWatermark(@Param("userId") Long userId,
                        @Param("subjectId") Long subjectId,
                        @Param("watermark") Long watermark);

    @Delete("DELETE FROM qb_user_subject_reset WHERE subject_id = #{subjectId}")
    int deleteBySubject(@Param("subjectId") Long subjectId);
}
