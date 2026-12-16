-- 2026-12-15 注册邮箱绑定改造：users_dev 增加 email 列与唯一索引
--
-- 说明：
--   1. MySQL 唯一索引允许多个 NULL，存量账号与微信扫码账号不受影响；
--   2. AuthModule 启动时也会通过 UserEmailSchemaInitializer 幂等检查并补齐该列与索引，
--      此脚本用于手工迁移与版本留档。

ALTER TABLE users_dev
    ADD COLUMN email VARCHAR(128) NULL AFTER phone,
    ADD UNIQUE KEY uk_users_dev_email (email);
