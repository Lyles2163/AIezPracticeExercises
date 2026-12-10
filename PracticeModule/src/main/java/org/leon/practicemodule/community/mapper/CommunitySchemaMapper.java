package org.leon.practicemodule.community.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

/** 幂等建表 DDL，随 PracticeModule 启动自动就绪。 */
@Mapper
public interface CommunitySchemaMapper {

    @Update("CREATE TABLE IF NOT EXISTS user_profile_ext ("
            + "user_id BIGINT NOT NULL,"
            + "nickname VARCHAR(64) NULL,"
            + "bio VARCHAR(200) NULL,"
            + "school VARCHAR(100) NULL,"
            + "major VARCHAR(100) NULL,"
            + "avatar_url VARCHAR(255) NULL,"
            + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (user_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureUserProfileExtTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_classroom ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "name VARCHAR(80) NOT NULL,"
            + "description VARCHAR(300) NULL,"
            + "invite_code VARCHAR(16) NOT NULL,"
            + "cover_tone VARCHAR(24) NOT NULL DEFAULT 'amber',"
            + "teacher_id BIGINT NOT NULL,"
            + "is_public TINYINT(1) NOT NULL DEFAULT 1,"
            + "status TINYINT NOT NULL DEFAULT 1,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_cm_class_invite (invite_code),"
            + "KEY idx_cm_class_teacher (teacher_id),"
            + "KEY idx_cm_class_public_status (is_public, status, id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureClassroomTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_class_member ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "class_id BIGINT NOT NULL,"
            + "user_id BIGINT NOT NULL,"
            + "role VARCHAR(16) NOT NULL DEFAULT 'STUDENT',"
            + "joined_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_cm_class_user (class_id, user_id),"
            + "KEY idx_cm_member_user (user_id, class_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureClassMemberTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_assignment ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "class_id BIGINT NOT NULL,"
            + "teacher_id BIGINT NOT NULL,"
            + "title VARCHAR(120) NOT NULL,"
            + "description VARCHAR(500) NULL,"
            + "subject_id BIGINT NULL,"
            + "subject_name VARCHAR(80) NULL,"
            + "deadline_at DATETIME NULL,"
            + "status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED',"
            + "question_count INT NOT NULL DEFAULT 0,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "KEY idx_cm_assign_class (class_id, created_at)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureAssignmentTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_assignment_question ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "assignment_id BIGINT NOT NULL,"
            + "source_question_id BIGINT NULL,"
            + "type TINYINT NOT NULL DEFAULT 1,"
            + "title TEXT NOT NULL,"
            + "options_json JSON NULL,"
            + "answer_json JSON NOT NULL,"
            + "analysis TEXT NULL,"
            + "difficulty TINYINT NOT NULL DEFAULT 2,"
            + "score INT NOT NULL DEFAULT 10,"
            + "sort_order INT NOT NULL DEFAULT 1,"
            + "PRIMARY KEY (id),"
            + "KEY idx_cm_aq_assign (assignment_id, sort_order, id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureAssignmentQuestionTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_assignment_submission ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "assignment_id BIGINT NOT NULL,"
            + "class_id BIGINT NOT NULL,"
            + "user_id BIGINT NOT NULL,"
            + "answers_json JSON NOT NULL,"
            + "total_questions INT NOT NULL DEFAULT 0,"
            + "correct_count INT NOT NULL DEFAULT 0,"
            + "earned_score INT NOT NULL DEFAULT 0,"
            + "max_score INT NOT NULL DEFAULT 0,"
            + "duration_seconds INT NOT NULL DEFAULT 0,"
            + "extra_duration_seconds INT NOT NULL DEFAULT 0,"
            + "submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_cm_sub_assign_user (assignment_id, user_id),"
            + "KEY idx_cm_sub_class_user (class_id, user_id, submitted_at)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureAssignmentSubmissionTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_study_session ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "user_id BIGINT NOT NULL,"
            + "class_id BIGINT NULL,"
            + "duration_seconds INT NOT NULL,"
            + "topic VARCHAR(100) NULL,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "KEY idx_cm_study_user_time (user_id, created_at),"
            + "KEY idx_cm_study_class_time (class_id, created_at)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureStudySessionTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_post ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "author_id BIGINT NOT NULL,"
            + "class_id BIGINT NULL,"
            + "visibility VARCHAR(16) NOT NULL DEFAULT 'PUBLIC',"
            + "content TEXT NOT NULL,"
            + "images_json JSON NULL,"
            + "tags_json JSON NULL,"
            + "like_count INT NOT NULL DEFAULT 0,"
            + "comment_count INT NOT NULL DEFAULT 0,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "KEY idx_cm_post_time (created_at, id),"
            + "KEY idx_cm_post_class (class_id, created_at, id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensurePostTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_post_like ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "post_id BIGINT NOT NULL,"
            + "user_id BIGINT NOT NULL,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_cm_post_like (post_id, user_id),"
            + "KEY idx_cm_like_post (post_id, id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensurePostLikeTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_post_comment ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "post_id BIGINT NOT NULL,"
            + "author_id BIGINT NOT NULL,"
            + "reply_to_comment_id BIGINT NULL,"
            + "reply_to_user_id BIGINT NULL,"
            + "content VARCHAR(600) NOT NULL,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "KEY idx_cm_comment_post (post_id, id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensurePostCommentTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_wall_note ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "author_id BIGINT NOT NULL,"
            + "author_alias VARCHAR(48) NULL,"
            + "content TEXT NOT NULL,"
            + "color VARCHAR(16) NOT NULL DEFAULT 'yellow',"
            + "pos_x INT NOT NULL DEFAULT 0,"
            + "pos_y INT NOT NULL DEFAULT 0,"
            + "rotation DECIMAL(4,2) NOT NULL DEFAULT 0.00,"
            + "card_style VARCHAR(16) NOT NULL DEFAULT 'NORMAL',"
            + "featured TINYINT(1) NOT NULL DEFAULT 0,"
            + "anonymous TINYINT(1) NOT NULL DEFAULT 0,"
            + "like_count INT NOT NULL DEFAULT 0,"
            + "reply_count INT NOT NULL DEFAULT 0,"
            + "report_count INT NOT NULL DEFAULT 0,"
            + "status TINYINT NOT NULL DEFAULT 1,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "KEY idx_wall_note_status_id (status, id),"
            + "KEY idx_wall_note_featured (status, featured, id),"
            + "KEY idx_wall_note_author (author_id, status)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureWallNoteTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_wall_note_like ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "note_id BIGINT NOT NULL,"
            + "user_id BIGINT NOT NULL,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_wall_note_like (note_id, user_id),"
            + "KEY idx_wall_like_user (user_id, note_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureWallNoteLikeTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_wall_note_reply ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "note_id BIGINT NOT NULL,"
            + "author_id BIGINT NOT NULL,"
            + "reply_to_reply_id BIGINT NULL,"
            + "reply_to_user_id BIGINT NULL,"
            + "content VARCHAR(500) NOT NULL,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "KEY idx_wall_reply_note (note_id, id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureWallNoteReplyTable();

    @Update("CREATE TABLE IF NOT EXISTS cm_wall_note_report ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "note_id BIGINT NOT NULL,"
            + "reporter_id BIGINT NOT NULL,"
            + "reason VARCHAR(160) NOT NULL,"
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (id),"
            + "UNIQUE KEY uk_wall_note_report (note_id, reporter_id),"
            + "KEY idx_wall_report_note (note_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureWallNoteReportTable();
}
