package org.leon.usermodule.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.usermodule.pojo.Users;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import java.util.List;

/**
* @author Administrator
* @description 针对表【users_dev(用户核心账号表)】的数据库操作Mapper
* @createDate 2026-09-10 15:29:46
* @Entity generator.pojo.Users
*/
@Mapper
public interface UsersMapper extends BaseMapper<Users> {

    List<Users> getUserInfo(Integer userId);

    @Select("SELECT u.id AS userId, u.username, u.RoleId AS roleId, u.status, u.phone, "
            + "u.created_at AS createdAt, u.last_login_at AS lastLoginAt, u.last_login_ip AS lastLoginIp, "
            + "e.nickname, e.bio, e.school, e.major, e.avatar_url AS avatarUrl "
            + "FROM users_dev u LEFT JOIN user_profile_ext e ON e.user_id = u.id "
            + "WHERE u.id = #{userId} LIMIT 1")
    UserProfileRow selectProfileById(@Param("userId") Long userId);

    @Select("SELECT u.id AS userId, u.username, u.RoleId AS roleId, u.status, u.phone, "
            + "u.created_at AS createdAt, u.last_login_at AS lastLoginAt, u.last_login_ip AS lastLoginIp, "
            + "e.nickname, e.bio, e.school, e.major, e.avatar_url AS avatarUrl "
            + "FROM users_dev u LEFT JOIN user_profile_ext e ON e.user_id = u.id "
            + "WHERE u.username = #{username} LIMIT 1")
    UserProfileRow selectProfileByUsername(@Param("username") String username);

    @Select("SELECT COUNT(*) FROM users_dev WHERE phone = #{phone} AND id <> #{userId}")
    long countPhoneOwnedByOther(@Param("phone") String phone, @Param("userId") Long userId);

    @Update("UPDATE users_dev SET phone = #{phone}, updated_at = NOW() WHERE id = #{userId}")
    int updatePhone(@Param("userId") Long userId, @Param("phone") String phone);
}




