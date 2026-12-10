-- ============================================================================
-- EZ-Up 知识图谱（类似 ExamCraft 知识图谱）数据表迁移脚本
-- 兼容 MySQL 8.0+，幂等执行（PracticeModule 启动时自动建表并初始化课程图谱）
-- ============================================================================

CREATE TABLE IF NOT EXISTS kg_course (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '课程图谱ID',
    course_key VARCHAR(40) NOT NULL COMMENT '唯一标识：gaoshu / ds_algo / java_core',
    title VARCHAR(80) NOT NULL COMMENT '课程名称',
    subtitle VARCHAR(160) NULL COMMENT '副标题',
    accent_color VARCHAR(24) NOT NULL DEFAULT '#10b981' COMMENT '主题强调色',
    subject_hint VARCHAR(64) NULL COMMENT '关联刷题科目关键词提示',
    sort_order INT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_kg_course_key (course_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识图谱课程表';

CREATE TABLE IF NOT EXISTS kg_chapter (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '章节ID',
    course_id BIGINT NOT NULL,
    chapter_no INT NOT NULL COMMENT '章节序号 1..N',
    title VARCHAR(100) NOT NULL COMMENT '章节标题',
    description VARCHAR(240) NULL COMMENT '章节简介',
    PRIMARY KEY (id),
    UNIQUE KEY uk_kg_chapter_no (course_id, chapter_no),
    KEY idx_kg_chapter_course (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识图谱章节表';

CREATE TABLE IF NOT EXISTS kg_node (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '知识点ID',
    course_id BIGINT NOT NULL,
    chapter_no INT NOT NULL COMMENT '所属章节序号',
    node_key VARCHAR(64) NOT NULL COMMENT '同课程内唯一编码',
    title VARCHAR(100) NOT NULL COMMENT '知识点名称',
    summary VARCHAR(500) NOT NULL COMMENT '核心定义与精讲概述',
    formulas_json JSON NULL COMMENT '核心公式/定理列表 JSON',
    pitfalls_json JSON NULL COMMENT '常见易错点列表 JSON',
    quiz_json JSON NULL COMMENT '内置通关小测验题列表 JSON',
    difficulty TINYINT NOT NULL DEFAULT 2 COMMENT '难度 1~3',
    importance VARCHAR(16) NOT NULL DEFAULT 'IMPORTANT' COMMENT '重要度：CORE核心 / IMPORTANT重要 / NORMAL一般',
    node_type VARCHAR(16) NOT NULL DEFAULT '概念' COMMENT '节点类型：概念/定理/公式/方法/性质/推论/运算',
    sort_order INT NOT NULL DEFAULT 1,
    creator_id BIGINT NOT NULL DEFAULT 0 COMMENT '0=系统内置，>0=用户自建',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_kg_node_key (course_id, node_key),
    KEY idx_kg_node_course_chap (course_id, chapter_no, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识图谱知识点表';

CREATE TABLE IF NOT EXISTS kg_edge (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '关系边ID',
    course_id BIGINT NOT NULL,
    from_node_id BIGINT NOT NULL COMMENT '前置/源知识点ID',
    to_node_id BIGINT NOT NULL COMMENT '后继/目标知识点ID',
    relation_type VARCHAR(20) NOT NULL DEFAULT 'PREREQUISITE' COMMENT 'PREREQUISITE前置解锁 / RELATED关联延伸',
    label VARCHAR(40) NULL COMMENT '关系说明',
    PRIMARY KEY (id),
    UNIQUE KEY uk_kg_edge_pair (course_id, from_node_id, to_node_id, relation_type),
    KEY idx_kg_edge_course (course_id),
    KEY idx_kg_edge_to (to_node_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识图谱关系边表';

CREATE TABLE IF NOT EXISTS kg_user_node_progress (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    node_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'LEARNING' COMMENT 'LEARNING学习中 / QUIZ_PENDING待测验 / MASTERED已掌握',
    quiz_best_score INT NOT NULL DEFAULT 0 COMMENT '测验最高分 0~100',
    quiz_attempts INT NOT NULL DEFAULT 0 COMMENT '测验次数',
    personal_note TEXT NULL COMMENT '用户个人学习笔记',
    mastered_at DATETIME NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_kg_user_node (user_id, node_id),
    KEY idx_kg_prog_user_course (user_id, course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户知识图谱学习进度表';
