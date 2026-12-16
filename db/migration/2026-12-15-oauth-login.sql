-- 2026-12-15 GitHub & QQ OAuth2 第三方登录：users_dev 与第三方账号绑定表
--
-- AuthModule 启动时 UserOAuthSchemaInitializer 也会幂等自动执行此建表语句；
-- 若生产库账号无 DDL 权限，可提前手工执行本脚本。

CREATE TABLE IF NOT EXISTS user_oauth (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id      BIGINT       NOT NULL COMMENT 'users_dev.id',
    provider     VARCHAR(32)  NOT NULL COMMENT '第三方平台标识：github / qq',
    provider_uid VARCHAR(128) NOT NULL COMMENT '平台内用户唯一标识（GitHub id / QQ openid）',
    unionid      VARCHAR(128) NULL     COMMENT '跨应用 unionid（可选）',
    nickname     VARCHAR(64)  NULL     COMMENT '第三方昵称',
    avatar_url   VARCHAR(512) NULL     COMMENT '第三方头像地址',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_oauth_provider_uid (provider, provider_uid),
    KEY idx_user_oauth_user_id (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户与第三方 OAuth 账号绑定表';
