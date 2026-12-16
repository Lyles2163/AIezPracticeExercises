package org.leon.authmodule.config;

import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.mapper.AuthMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时幂等确保 users_dev.email 列与唯一索引 uk_users_dev_email 已就绪，
 * 避免未手动执行迁移脚本时注册或查档案直接报未知列异常。
 */
@Slf4j
@Component
public class UserEmailSchemaInitializer implements ApplicationRunner {

    private final AuthMapper authMapper;

    public UserEmailSchemaInitializer(AuthMapper authMapper) {
        this.authMapper = authMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            if (authMapper.countEmailColumn() == 0) {
                authMapper.addEmailColumn();
                log.info("[Schema] 已自动为 users_dev 添加 email 列");
            }
            if (authMapper.countEmailUniqueIndex() == 0) {
                authMapper.addEmailUniqueIndex();
                log.info("[Schema] 已自动为 users_dev 创建唯一索引 uk_users_dev_email");
            }
        } catch (Exception e) {
            log.warn("自动初始化 users_dev.email 列或唯一索引失败（若已手工执行迁移脚本可忽略）: {}", e.getMessage());
        }
    }
}
