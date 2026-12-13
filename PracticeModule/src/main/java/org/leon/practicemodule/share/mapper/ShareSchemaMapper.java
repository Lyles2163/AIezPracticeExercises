package org.leon.practicemodule.share.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

/** 幂等建表 Mapper，供 ShareSchemaInitializer 在启动时调用。 */
@Mapper
public interface ShareSchemaMapper {

    @Update("CREATE TABLE IF NOT EXISTS `qb_resource_share` ("
            + "`id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,"
            + "`resource_type` VARCHAR(24) NOT NULL,"
            + "`resource_id` BIGINT UNSIGNED NOT NULL,"
            + "`owner_id` BIGINT UNSIGNED NOT NULL,"
            + "`share_status` VARCHAR(16) NOT NULL DEFAULT 'PRIVATE',"
            + "`submit_note` VARCHAR(300) NULL,"
            + "`reviewer_id` BIGINT UNSIGNED NULL,"
            + "`review_note` VARCHAR(500) NULL,"
            + "`submitted_at` DATETIME NULL,"
            + "`reviewed_at` DATETIME NULL,"
            + "`created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "`updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (`id`),"
            + "UNIQUE KEY `uk_share_res` (`resource_type`, `resource_id`),"
            + "KEY `idx_share_status_type` (`share_status`, `resource_type`, `submitted_at`),"
            + "KEY `idx_share_owner` (`owner_id`, `resource_type`)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureResourceShareTable();

    @Update("CREATE TABLE IF NOT EXISTS `qb_share_review_log` ("
            + "`id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,"
            + "`resource_type` VARCHAR(24) NOT NULL,"
            + "`resource_id` BIGINT UNSIGNED NOT NULL,"
            + "`operator_id` BIGINT UNSIGNED NOT NULL,"
            + "`action` VARCHAR(24) NOT NULL,"
            + "`from_status` VARCHAR(16) NULL,"
            + "`to_status` VARCHAR(16) NOT NULL,"
            + "`note` VARCHAR(500) NULL,"
            + "`created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (`id`),"
            + "KEY `idx_log_res` (`resource_type`, `resource_id`, `created_at`)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureShareReviewLogTable();
}
