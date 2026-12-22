package org.leon.practicemodule.config;

import lombok.extern.slf4j.Slf4j;
import org.leon.practicemodule.mapper.QbUserSubjectResetMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时幂等初始化刷题进度重置水位表。 */
@Slf4j
@Component
public class PracticeResetSchemaInitializer implements ApplicationRunner {

    private final QbUserSubjectResetMapper resetMapper;

    public PracticeResetSchemaInitializer(QbUserSubjectResetMapper resetMapper) {
        this.resetMapper = resetMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            resetMapper.ensureResetTable();
        } catch (Exception e) {
            log.warn("自动初始化刷题重置水位表失败（若已手工执行迁移可忽略）: {}", e.getMessage());
        }
    }
}
