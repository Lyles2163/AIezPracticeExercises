-- 2026-12-17 刷题进度无损重置水位表
-- 说明：服务启动时也会由 PracticeResetSchemaInitializer 自动执行 CREATE TABLE IF NOT EXISTS，
-- 若生产库账号禁用应用 DDL 权限，可手工执行本脚本：
--   docker exec -i ez-mysql mysql -uroot -p'<密码>' ezpracticeexercises < db/migration/2026-12-17-practice-subject-reset.sql

CREATE TABLE IF NOT EXISTS `qb_user_subject_reset` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL COMMENT '用户ID',
  `subject_id` BIGINT UNSIGNED NOT NULL COMMENT '科目ID',
  `reset_after_record_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '重置水位：刷题进度仅统计 id > 该水位的作答记录',
  `reset_count` INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计重置次数',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_subject` (`user_id`, `subject_id`),
  KEY `idx_subject` (`subject_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题库-用户科目刷题重置水位表';
