package org.leon.usermodule.config;

import lombok.extern.slf4j.Slf4j;
import org.leon.usermodule.mapper.UserProfileExtMapper;
import org.leon.usermodule.mapper.UsersMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时幂等确保 user_profile_ext 扩展表与 users_dev.email 列已就绪，免去手工跑脚本时漏建导致报错。 */
@Slf4j
@Component
public class UserProfileSchemaInitializer implements ApplicationRunner {

    private final UserProfileExtMapper extMapper;
    private final UsersMapper usersMapper;

    public UserProfileSchemaInitializer(UserProfileExtMapper extMapper, UsersMapper usersMapper) {
        this.extMapper = extMapper;
        this.usersMapper = usersMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            extMapper.ensureTableExists();
        } catch (Exception e) {
            log.warn("自动初始化 user_profile_ext 表失败（若已手工执行迁移可忽略）: {}", e.getMessage());
        }
        try {
            if (usersMapper.countUsersEmailColumn() == 0) {
                usersMapper.addUsersEmailColumn();
            }
            if (usersMapper.countUsersEmailUniqueIndex() == 0) {
                usersMapper.addUsersEmailUniqueIndex();
            }
        } catch (Exception e) {
            log.warn("自动初始化 users_dev.email 列失败（若已手工执行迁移可忽略）: {}", e.getMessage());
        }
    }
}
