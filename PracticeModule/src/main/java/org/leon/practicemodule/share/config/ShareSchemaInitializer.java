package org.leon.practicemodule.share.config;

import lombok.extern.slf4j.Slf4j;
import org.leon.practicemodule.share.mapper.ShareSchemaMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时幂等初始化共享与审核所需表结构。 */
@Slf4j
@Component
public class ShareSchemaInitializer implements ApplicationRunner {

    private final ShareSchemaMapper schemaMapper;

    public ShareSchemaInitializer(ShareSchemaMapper schemaMapper) {
        this.schemaMapper = schemaMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            schemaMapper.ensureResourceShareTable();
            schemaMapper.ensureShareReviewLogTable();
        } catch (Exception e) {
            log.warn("自动初始化共享审核表失败（若已手工执行迁移可忽略）: {}", e.getMessage());
        }
    }
}
