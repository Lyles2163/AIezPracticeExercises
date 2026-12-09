-- 2026-12-09 用户个人资料与头像扩展表：user_profile_ext
--
-- 设计说明：
-- 1. 采用 1:1 扩展表逻辑关联 users_dev.id，不改动 users_dev 既有列，
--    确保 AuthModule / Login / Register / UsersMapper.xml 零回归风险。
-- 2. 保存用户可自主编辑的昵称、个人简介、学校、专业/方向与头像访问路径。

CREATE TABLE IF NOT EXISTS `user_profile_ext` (
  `user_id`    BIGINT       NOT NULL COMMENT '用户ID，逻辑关联 users_dev.id',
  `nickname`   VARCHAR(64)  NULL     COMMENT '自定义显示昵称',
  `bio`        VARCHAR(200) NULL     COMMENT '个人简介/学习签名',
  `school`     VARCHAR(100) NULL     COMMENT '学校或所在组织',
  `major`      VARCHAR(100) NULL     COMMENT '专业或技术方向',
  `avatar_url` VARCHAR(255) NULL     COMMENT '头像路径（经网关 /user/avatar/{filename}）',
  `updated_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户个人资料扩展表';
