package org.leon.authmodule.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.authmodule.pojo.Users;

@Mapper
public interface AuthMapper extends BaseMapper<Users> {
    void register(@Param("username") String username,
                  @Param("encodedPassword") String encodedPassword,
                  @Param("phone") String phone,
                  @Param("email") String email);

    Users selectByUsername(String username);

    Users selectByUserId(Long userID);

    Users selectByEmail(@Param("email") String email);

    long countByEmail(@Param("email") String email);

    int updatePasswordById(@Param("userId") Long userId, @Param("encodedPassword") String encodedPassword);

    /** 第三方 OAuth 首次登录建号：只写 username / password_hash，其余列走库默认值，回填自增 id */
    int insertOAuthUser(Users user);

    void updateLastLogin(@Param("userId") Long userId, @Param("ip") String ip);

    long countUsers();

    @Select("SELECT COUNT(*) FROM information_schema.COLUMNS "
            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users_dev' AND COLUMN_NAME = 'email'")
    int countEmailColumn();

    @Update("ALTER TABLE users_dev ADD COLUMN email VARCHAR(128) NULL AFTER phone")
    void addEmailColumn();

    @Select("SELECT COUNT(*) FROM information_schema.STATISTICS "
            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users_dev' AND INDEX_NAME = 'uk_users_dev_email'")
    int countEmailUniqueIndex();

    @Update("ALTER TABLE users_dev ADD UNIQUE KEY uk_users_dev_email (email)")
    void addEmailUniqueIndex();
}
