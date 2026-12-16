package org.leon.authmodule.config;

import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.mapper.UserOAuthMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时幂等确保 user_oauth 表已就绪，
 * 避免部署到云服务器后漏跑 2026-12-15-oauth-login.sql 导致第三方登录入库失败。
 */
@Slf4j
@Component
public class UserOAuthSchemaInitializer implements ApplicationRunner {

    private final UserOAuthMapper userOAuthMapper;

    public UserOAuthSchemaInitializer(UserOAuthMapper userOAuthMapper) {
        this.userOAuthMapper = userOAuthMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            if (userOAuthMapper.countUserOAuthTable() == 0) {
                userOAuthMapper.createUserOAuthTableIfNotExists();
                log.info("[Schema] 已自动创建 user_oauth 表");
            }
        } catch (Exception e) {
            log.warn("自动初始化 user_oauth 表失败（若已手工执行迁移脚本可忽略）: {}", e.getMessage());
        }
    }
}
