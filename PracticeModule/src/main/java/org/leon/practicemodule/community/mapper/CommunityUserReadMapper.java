package org.leon.practicemodule.community.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/** 批量读取用户头像与昵称（只读 users_dev + user_profile_ext），杜绝循环查库。 */
@Mapper
public interface CommunityUserReadMapper {

    record UserBriefRow(
            Long userId,
            String username,
            String roleId,
            String nickname,
            String avatarUrl
    ) {
    }

    @Select("<script>SELECT u.id AS userId, u.username, u.RoleId AS roleId, "
            + "e.nickname, e.avatar_url AS avatarUrl "
            + "FROM users_dev u LEFT JOIN user_profile_ext e ON e.user_id = u.id "
            + "WHERE u.id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach>"
            + "</script>")
    List<UserBriefRow> selectBriefByIds(@Param("ids") Collection<Long> ids);

    @Select("SELECT u.id AS userId, u.username, u.RoleId AS roleId, "
            + "e.nickname, e.avatar_url AS avatarUrl "
            + "FROM users_dev u LEFT JOIN user_profile_ext e ON e.user_id = u.id "
            + "WHERE u.id = #{userId} LIMIT 1")
    UserBriefRow selectBriefById(@Param("userId") Long userId);
}
