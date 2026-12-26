package org.leon.aimodule.chat.provider;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 只读查询 users_dev 角色列，用于公共 AI 管理接口的服务端权威管理员校验。
 */
@Mapper
public interface AiUserRoleMapper {

    @Select("SELECT CAST(RoleId AS CHAR) FROM users_dev WHERE username = #{userName} LIMIT 1")
    String selectRoleIdByUserName(@Param("userName") String userName);

    @Select("SELECT CAST(RoleId AS CHAR) FROM users_dev WHERE id = #{userId} LIMIT 1")
    String selectRoleIdById(@Param("userId") Long userId);
}
