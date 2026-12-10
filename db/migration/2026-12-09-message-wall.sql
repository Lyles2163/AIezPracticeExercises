-- ============================================================================
-- EZ-Up 无限画布留言墙（类似 ExamCraft Message Wall）数据表迁移脚本
-- 兼容 MySQL 8.0+，幂等执行（PracticeModule 启动时也会自动确保建表）
-- ============================================================================

CREATE TABLE IF NOT EXISTS cm_wall_note (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '便签ID',
    author_id BIGINT NOT NULL COMMENT '作者用户ID（0表示官方初始欢迎便签）',
    author_alias VARCHAR(48) NULL COMMENT '自定义显示名（匿名或官方便签用）',
    content TEXT NOT NULL COMMENT '便签正文',
    color VARCHAR(16) NOT NULL DEFAULT 'yellow' COMMENT '便签纸色：yellow/purple/pink/blue/orange/green',
    pos_x INT NOT NULL DEFAULT 0 COMMENT '无限画布世界坐标 X',
    pos_y INT NOT NULL DEFAULT 0 COMMENT '无限画布世界坐标 Y',
    rotation DECIMAL(4,2) NOT NULL DEFAULT 0.00 COMMENT '纸张轻微倾斜角（-5.00 ~ +5.00）',
    card_style VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT '卡片样式：NORMAL/FEATURED/MILESTONE',
    featured TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否精选：1精选 0普通',
    anonymous TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否匿名展示：1匿名 0实名',
    like_count INT NOT NULL DEFAULT 0 COMMENT '点赞数',
    reply_count INT NOT NULL DEFAULT 0 COMMENT '回复数',
    report_count INT NOT NULL DEFAULT 0 COMMENT '举报数',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '状态：1展示 0已删除/隐藏',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_wall_note_status_id (status, id),
    KEY idx_wall_note_featured (status, featured, id),
    KEY idx_wall_note_author (author_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='无限画布留言墙便签表';

CREATE TABLE IF NOT EXISTS cm_wall_note_like (
    id BIGINT NOT NULL AUTO_INCREMENT,
    note_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wall_note_like (note_id, user_id),
    KEY idx_wall_like_user (user_id, note_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='留言墙便签点赞表';

CREATE TABLE IF NOT EXISTS cm_wall_note_reply (
    id BIGINT NOT NULL AUTO_INCREMENT,
    note_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    reply_to_reply_id BIGINT NULL,
    reply_to_user_id BIGINT NULL,
    content VARCHAR(500) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_wall_reply_note (note_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='留言墙便签回复表';

CREATE TABLE IF NOT EXISTS cm_wall_note_report (
    id BIGINT NOT NULL AUTO_INCREMENT,
    note_id BIGINT NOT NULL,
    reporter_id BIGINT NOT NULL,
    reason VARCHAR(160) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wall_note_report (note_id, reporter_id),
    KEY idx_wall_report_note (note_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='留言墙便签举报表';
