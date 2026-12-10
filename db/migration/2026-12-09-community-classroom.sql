-- 2026-12-09 圈子与班级协作模块建表迁移（cm_*）
--
-- 设计说明：
-- 1. 全部采用独立 cm_* 前缀表，逻辑关联 users_dev.id / qb_subject.id / qb_question.id，不改既有表结构。
-- 2. 涵盖四大核心能力：
--    - 班级管理（cm_classroom / cm_class_member）
--    - 老师发布习题 & 同学作答练习（cm_assignment / cm_assignment_question / cm_assignment_submission）
--    - 班级刷题时长 & 学习时长排行榜（结合 qb_user_answer_record + oj_submission + cm_assignment_submission + cm_study_session）
--    - 朋友圈动态 / 评论 / 点赞（cm_post / cm_post_like / cm_post_comment）

CREATE TABLE IF NOT EXISTS `cm_classroom` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(80)  NOT NULL COMMENT '班级名称',
  `description` VARCHAR(300) NULL     COMMENT '班级简介与公告',
  `invite_code` VARCHAR(16)  NOT NULL COMMENT '入班邀请码',
  `cover_tone`  VARCHAR(24)  NOT NULL DEFAULT 'amber' COMMENT '班级主题色：amber/emerald/sky/violet/rose',
  `teacher_id`  BIGINT       NOT NULL COMMENT '创建者/班主任 users_dev.id',
  `is_public`   TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '1公开可发现 0仅邀请码加入',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 0归档',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cm_class_invite` (`invite_code`),
  KEY `idx_cm_class_teacher` (`teacher_id`),
  KEY `idx_cm_class_public_status` (`is_public`, `status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-班级表';

CREATE TABLE IF NOT EXISTS `cm_class_member` (
  `id`        BIGINT      NOT NULL AUTO_INCREMENT,
  `class_id`  BIGINT      NOT NULL COMMENT '班级ID',
  `user_id`   BIGINT      NOT NULL COMMENT '成员用户ID',
  `role`      VARCHAR(16) NOT NULL DEFAULT 'STUDENT' COMMENT 'TEACHER / STUDENT',
  `joined_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cm_class_user` (`class_id`, `user_id`),
  KEY `idx_cm_member_user` (`user_id`, `class_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-班级成员表';

CREATE TABLE IF NOT EXISTS `cm_assignment` (
  `id`             BIGINT       NOT NULL AUTO_INCREMENT,
  `class_id`       BIGINT       NOT NULL COMMENT '所属班级ID',
  `teacher_id`     BIGINT       NOT NULL COMMENT '发布老师用户ID',
  `title`          VARCHAR(120) NOT NULL COMMENT '练习任务标题',
  `description`    VARCHAR(500) NULL     COMMENT '练习说明与要求',
  `subject_id`     BIGINT       NULL     COMMENT '关联科目ID（可选）',
  `subject_name`   VARCHAR(80)  NULL     COMMENT '关联科目名（冗余展示）',
  `deadline_at`    DATETIME     NULL     COMMENT '截止时间（可选）',
  `status`         VARCHAR(16)  NOT NULL DEFAULT 'PUBLISHED' COMMENT 'PUBLISHED / CLOSED',
  `question_count` INT          NOT NULL DEFAULT 0 COMMENT '题目数量',
  `created_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_cm_assign_class` (`class_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-班级习题任务表';

CREATE TABLE IF NOT EXISTS `cm_assignment_question` (
  `id`                 BIGINT   NOT NULL AUTO_INCREMENT,
  `assignment_id`      BIGINT   NOT NULL COMMENT '所属任务ID',
  `source_question_id` BIGINT   NULL     COMMENT '引用题库原题ID（自定义题为空）',
  `type`               TINYINT  NOT NULL DEFAULT 1 COMMENT '题型：1单选 2多选 3判断 4填空 5简答',
  `title`              TEXT     NOT NULL COMMENT '题干',
  `options_json`       JSON     NULL     COMMENT '选项 JSON 数组',
  `answer_json`        JSON     NOT NULL COMMENT '标准答案 JSON（与 AnswerGrader 口径一致）',
  `analysis`           TEXT     NULL     COMMENT '题目解析',
  `difficulty`         TINYINT  NOT NULL DEFAULT 2 COMMENT '难度：1简单 2中等 3困难',
  `score`              INT      NOT NULL DEFAULT 10 COMMENT '单题分值',
  `sort_order`         INT      NOT NULL DEFAULT 1 COMMENT '排序序号',
  PRIMARY KEY (`id`),
  KEY `idx_cm_aq_assign` (`assignment_id`, `sort_order`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-班级习题题目表';

CREATE TABLE IF NOT EXISTS `cm_assignment_submission` (
  `id`                     BIGINT   NOT NULL AUTO_INCREMENT,
  `assignment_id`          BIGINT   NOT NULL COMMENT '所属任务ID',
  `class_id`               BIGINT   NOT NULL COMMENT '所属班级ID',
  `user_id`                BIGINT   NOT NULL COMMENT '提交人用户ID',
  `answers_json`           JSON     NOT NULL COMMENT '逐题作答与判分明细',
  `total_questions`        INT      NOT NULL DEFAULT 0,
  `correct_count`          INT      NOT NULL DEFAULT 0,
  `earned_score`           INT      NOT NULL DEFAULT 0,
  `max_score`              INT      NOT NULL DEFAULT 0,
  `duration_seconds`       INT      NOT NULL DEFAULT 0 COMMENT '本次练习总用时（秒）',
  `extra_duration_seconds` INT      NOT NULL DEFAULT 0 COMMENT '仅自定义题占用的未入 qb_user_answer_record 用时（秒），防排行重复计费',
  `submitted_at`           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cm_sub_assign_user` (`assignment_id`, `user_id`),
  KEY `idx_cm_sub_class_user` (`class_id`, `user_id`, `submitted_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-班级习题提交记录表';

CREATE TABLE IF NOT EXISTS `cm_study_session` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`          BIGINT       NOT NULL COMMENT '学习用户ID',
  `class_id`         BIGINT       NULL     COMMENT '关联班级ID（可选）',
  `duration_seconds` INT          NOT NULL COMMENT '本次专注学习时长（秒）',
  `topic`            VARCHAR(100) NULL     COMMENT '学习主题/内容',
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_cm_study_user_time` (`user_id`, `created_at`),
  KEY `idx_cm_study_class_time` (`class_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-专注学习时长打卡记录表';

CREATE TABLE IF NOT EXISTS `cm_post` (
  `id`            BIGINT      NOT NULL AUTO_INCREMENT,
  `author_id`     BIGINT      NOT NULL COMMENT '发布者用户ID',
  `class_id`      BIGINT      NULL     COMMENT '所属班级ID（全部圈子动态可为空）',
  `visibility`    VARCHAR(16) NOT NULL DEFAULT 'PUBLIC' COMMENT 'PUBLIC / CLASS',
  `content`       TEXT        NOT NULL COMMENT '动态文字内容',
  `images_json`   JSON        NULL     COMMENT '配图路径 JSON 数组',
  `tags_json`     JSON        NULL     COMMENT '话题标签 JSON 数组',
  `like_count`    INT         NOT NULL DEFAULT 0,
  `comment_count` INT         NOT NULL DEFAULT 0,
  `created_at`    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_cm_post_time` (`created_at`, `id`),
  KEY `idx_cm_post_class` (`class_id`, `created_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-朋友圈动态表';

CREATE TABLE IF NOT EXISTS `cm_post_like` (
  `id`         BIGINT   NOT NULL AUTO_INCREMENT,
  `post_id`    BIGINT   NOT NULL,
  `user_id`    BIGINT   NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cm_post_like` (`post_id`, `user_id`),
  KEY `idx_cm_like_post` (`post_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-动态点赞表';

CREATE TABLE IF NOT EXISTS `cm_post_comment` (
  `id`                  BIGINT       NOT NULL AUTO_INCREMENT,
  `post_id`             BIGINT       NOT NULL,
  `author_id`           BIGINT       NOT NULL,
  `reply_to_comment_id` BIGINT       NULL,
  `reply_to_user_id`    BIGINT       NULL,
  `content`             VARCHAR(600) NOT NULL,
  `created_at`          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_cm_comment_post` (`post_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='圈子-动态评论表';
