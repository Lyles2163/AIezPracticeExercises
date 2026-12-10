package org.leon.practicemodule.graph.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

/** 知识图谱 5 张核心表幂等自动建表 DDL。 */
@Mapper
public interface GraphSchemaMapper {

    @Update("CREATE TABLE IF NOT EXISTS kg_course ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "course_key VARCHAR(40) NOT NULL,"
            + "title VARCHAR(80) NOT NULL,"
            + "subtitle VARCHAR(160) NULL,"
            + "accent_color VARCHAR(24) NOT NULL DEFAULT '#10b981',"
            + "subject_hint VARCHAR(64) NULL,"
            + "sort_order INT NOT NULL DEFAULT 1,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_kg_course_key (course_key)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureCourseTable();

    @Update("CREATE TABLE IF NOT EXISTS kg_chapter ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "course_id BIGINT NOT NULL,"
            + "chapter_no INT NOT NULL,"
            + "title VARCHAR(100) NOT NULL,"
            + "description VARCHAR(240) NULL,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_kg_chapter_no (course_id, chapter_no),"
            + "KEY idx_kg_chapter_course (course_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureChapterTable();

    @Update("CREATE TABLE IF NOT EXISTS kg_node ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "course_id BIGINT NOT NULL,"
            + "chapter_no INT NOT NULL,"
            + "node_key VARCHAR(64) NOT NULL,"
            + "title VARCHAR(100) NOT NULL,"
            + "summary VARCHAR(500) NOT NULL,"
            + "formulas_json JSON NULL,"
            + "pitfalls_json JSON NULL,"
            + "quiz_json JSON NULL,"
            + "difficulty TINYINT NOT NULL DEFAULT 2,"
            + "importance VARCHAR(16) NOT NULL DEFAULT 'IMPORTANT',"
            + "node_type VARCHAR(16) NOT NULL DEFAULT '概念',"
            + "sort_order INT NOT NULL DEFAULT 1,"
            + "creator_id BIGINT NOT NULL DEFAULT 0,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_kg_node_key (course_id, node_key),"
            + "KEY idx_kg_node_course_chap (course_id, chapter_no, sort_order)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureNodeTable();

    @Update("CREATE TABLE IF NOT EXISTS kg_edge ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "course_id BIGINT NOT NULL,"
            + "from_node_id BIGINT NOT NULL,"
            + "to_node_id BIGINT NOT NULL,"
            + "relation_type VARCHAR(20) NOT NULL DEFAULT 'PREREQUISITE',"
            + "label VARCHAR(40) NULL,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_kg_edge_pair (course_id, from_node_id, to_node_id, relation_type),"
            + "KEY idx_kg_edge_course (course_id),"
            + "KEY idx_kg_edge_to (to_node_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureEdgeTable();

    @Update("CREATE TABLE IF NOT EXISTS kg_user_node_progress ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "user_id BIGINT NOT NULL,"
            + "course_id BIGINT NOT NULL,"
            + "node_id BIGINT NOT NULL,"
            + "status VARCHAR(20) NOT NULL DEFAULT 'LEARNING',"
            + "quiz_best_score INT NOT NULL DEFAULT 0,"
            + "quiz_attempts INT NOT NULL DEFAULT 0,"
            + "personal_note TEXT NULL,"
            + "mastered_at DATETIME NULL,"
            + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_kg_user_node (user_id, node_id),"
            + "KEY idx_kg_prog_user_course (user_id, course_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureProgressTable();
}
