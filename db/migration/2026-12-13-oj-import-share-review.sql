-- 2026-12-13 编程题导入与题库统一共享审核建表：qb_resource_share + qb_share_review_log
--
-- 目标库：本地 MySQL（localhost:3306）的 ezpracticeexercises。
--
-- 设计说明：
-- 1. 绝不改动 qb_subject / qb_question / qb_paper / oj_problem / oj_testcase 原有列，
--    100% 保持 QbEntityColumnTest 的严格列约束与既有 SQL 零破坏。
-- 2. 统一承载两种可共享资源的归属与审批状态：
--    - resource_type = 'SUBJECT'    ：普通个人题库科目（qb_subject.id）
--    - resource_type = 'OJ_PROBLEM' ：个人导入的编程题（oj_problem.id）
-- 3. 向后兼容约定：
--    - 存量系统公共科目（qb_subject.owner_id=1 且 subject_key 不以 u1_ 开头）天然公共只读；
--    - 存量无 qb_resource_share 记录的 oj_problem 天然视为系统内置公共编程题；
--    - 用户新建/导入的编程题落库时同步写入一条 PRIVATE 记录，审核通过（APPROVED）后对全站开放。
-- 4. 启动时 ShareSchemaInitializer 也会幂等执行 CREATE TABLE IF NOT EXISTS，免去手工漏跑迁移。

CREATE TABLE IF NOT EXISTS `qb_resource_share` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `resource_type` VARCHAR(24)     NOT NULL COMMENT '资源类型：SUBJECT / OJ_PROBLEM',
  `resource_id`   BIGINT UNSIGNED NOT NULL COMMENT '资源ID（qb_subject.id 或 oj_problem.id）',
  `owner_id`      BIGINT UNSIGNED NOT NULL COMMENT '归属作者用户ID（users_dev.id）',
  `share_status`  VARCHAR(16)     NOT NULL DEFAULT 'PRIVATE'
                  COMMENT '共享状态：PRIVATE私有 / PENDING待审核 / APPROVED已共享 / REJECTED已驳回',
  `submit_note`   VARCHAR(300)    NULL     COMMENT '作者申请共享时的备注说明',
  `reviewer_id`   BIGINT UNSIGNED NULL     COMMENT '最近处理的管理员用户ID',
  `review_note`   VARCHAR(500)    NULL     COMMENT '管理员审核通过/驳回/强制下架说明',
  `submitted_at`  DATETIME        NULL     COMMENT '最近一次提交共享申请时间',
  `reviewed_at`   DATETIME        NULL     COMMENT '最近一次管理员审核时间',
  `created_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_share_res` (`resource_type`, `resource_id`),
  KEY `idx_share_status_type` (`share_status`, `resource_type`, `submitted_at`),
  KEY `idx_share_owner` (`owner_id`, `resource_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题库与编程题统一共享审核状态表';

CREATE TABLE IF NOT EXISTS `qb_share_review_log` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `resource_type` VARCHAR(24)     NOT NULL COMMENT '资源类型：SUBJECT / OJ_PROBLEM',
  `resource_id`   BIGINT UNSIGNED NOT NULL COMMENT '资源ID',
  `operator_id`   BIGINT UNSIGNED NOT NULL COMMENT '操作人用户ID',
  `action`        VARCHAR(24)     NOT NULL
                  COMMENT '操作：SUBMIT / APPROVE / REJECT / WITHDRAW / FORCE_UNSHARE / AUTO_RESET_ON_EDIT',
  `from_status`   VARCHAR(16)     NULL     COMMENT '变更前状态',
  `to_status`     VARCHAR(16)     NOT NULL COMMENT '变更后状态',
  `note`          VARCHAR(500)    NULL     COMMENT '备注或理由',
  `created_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_log_res` (`resource_type`, `resource_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题库与编程题共享审核流转日志表';
