package org.leon.usermodule.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/** 针对 user_profile_ext 扩展表的持久化读写（不触碰 users_dev 既有结构） */
@Mapper
public interface UserProfileExtMapper {

    @Update("CREATE TABLE IF NOT EXISTS user_profile_ext ("
            + "user_id BIGINT NOT NULL COMMENT '用户ID，逻辑关联 users_dev.id',"
            + "nickname VARCHAR(64) NULL COMMENT '自定义显示昵称',"
            + "bio VARCHAR(200) NULL COMMENT '个人简介/学习签名',"
            + "school VARCHAR(100) NULL COMMENT '学校或所在组织',"
            + "major VARCHAR(100) NULL COMMENT '专业或技术方向',"
            + "avatar_url VARCHAR(255) NULL COMMENT '头像访问路径',"
            + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "PRIMARY KEY (user_id)"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci")
    void ensureTableExists();

    @Insert("INSERT INTO user_profile_ext (user_id, nickname, bio, school, major, updated_at) "
            + "VALUES (#{userId}, #{nickname}, #{bio}, #{school}, #{major}, NOW()) "
            + "ON DUPLICATE KEY UPDATE "
            + "nickname = VALUES(nickname), bio = VALUES(bio), "
            + "school = VALUES(school), major = VALUES(major), updated_at = NOW()")
    int upsertProfileExt(@Param("userId") Long userId,
                         @Param("nickname") String nickname,
                         @Param("bio") String bio,
                         @Param("school") String school,
                         @Param("major") String major);

    @Insert("INSERT INTO user_profile_ext (user_id, avatar_url, updated_at) "
            + "VALUES (#{userId}, #{avatarUrl}, NOW()) "
            + "ON DUPLICATE KEY UPDATE avatar_url = VALUES(avatar_url), updated_at = NOW()")
    int upsertAvatarUrl(@Param("userId") Long userId, @Param("avatarUrl") String avatarUrl);
}
