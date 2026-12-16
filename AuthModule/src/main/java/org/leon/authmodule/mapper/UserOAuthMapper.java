package org.leon.authmodule.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.authmodule.pojo.UserOAuth;

@Mapper
public interface UserOAuthMapper extends BaseMapper<UserOAuth> {

    @Select("SELECT * FROM user_oauth WHERE provider = #{provider} AND provider_uid = #{providerUid} LIMIT 1")
    UserOAuth selectByProviderAndUid(@Param("provider") String provider,
                                     @Param("providerUid") String providerUid);

    @Select("SELECT COUNT(*) FROM information_schema.TABLES "
            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_oauth'")
    int countUserOAuthTable();

    @Update("""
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
            ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户与第三方 OAuth 账号绑定表'
            """)
    void createUserOAuthTableIfNotExists();
}
