package org.leon.authmodule.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.pojo.Users;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 集成测试：验证 register 把 phone / email 落库，且唯一索引冲突抛出带索引名的 DuplicateKeyException。
 */
@SpringBootTest
class AuthMapperRegisterTest {

    private static final String USERNAME = "mq_it_phone_20261012";
    private static final String PHONE = "13800001234";
    private static final String EMAIL = "it_email_20261215@163.com";

    @Autowired
    private AuthMapper authMapper;

    @AfterEach
    void cleanUp() {
        authMapper.delete(new LambdaQueryWrapper<Users>().eq(Users::getUsername, USERNAME));
        authMapper.delete(new LambdaQueryWrapper<Users>().eq(Users::getUsername, USERNAME + "_2"));
    }

    private Users findByName(String username) {
        return authMapper.selectOne(new LambdaQueryWrapper<Users>().eq(Users::getUsername, username));
    }

    @Test
    @DisplayName("register 把 phone 与 email 写进 users_dev")
    void shouldPersistPhoneAndEmail() {
        authMapper.register(USERNAME, "$2a$10$itertesthash", PHONE, EMAIL);

        Users saved = findByName(USERNAME);
        assertNotNull(saved, "注册后应能按用户名查回该行");
        assertEquals(PHONE, saved.getPhone());
        assertEquals(EMAIL, saved.getEmail());
        assertEquals(USERNAME, saved.getUsername());
        assertNotNull(saved.getId());
        assertEquals(1L, authMapper.countByEmail(EMAIL));
    }

    @Test
    @DisplayName("同一邮箱换用户名再注册：撞 uk_users_dev_email，抛 DuplicateKeyException")
    void shouldRejectDuplicateEmail() {
        authMapper.register(USERNAME, "$2a$10$itertesthash", null, EMAIL);

        DuplicateKeyException e = assertThrows(DuplicateKeyException.class,
                () -> authMapper.register(USERNAME + "_2", "$2a$10$itertesthash", null, EMAIL));
        assertTrue(e.getMostSpecificCause().getMessage().contains("uk_users_dev_email"),
                "异常信息里必须带索引名，服务层才能分辨是邮箱冲突");
    }

    @Test
    @DisplayName("同一手机号换用户名再注册：撞 uk_users_dev_phone，抛 DuplicateKeyException")
    void shouldRejectDuplicatePhone() {
        authMapper.register(USERNAME, "$2a$10$itertesthash", PHONE, null);

        DuplicateKeyException e = assertThrows(DuplicateKeyException.class,
                () -> authMapper.register(USERNAME + "_2", "$2a$10$itertesthash", PHONE, null));
        assertTrue(e.getMostSpecificCause().getMessage().contains("uk_users_dev_phone"),
                "异常信息里必须带索引名，服务层才能分辨是手机号冲突");
    }

    @Test
    @DisplayName("countUsers 统计 users_dev 当前行数，注册新用户后应 +1")
    void shouldCountUsersAccurately() {
        long before = authMapper.countUsers();
        authMapper.register(USERNAME, "$2a$10$itertesthash", PHONE, EMAIL);
        long after = authMapper.countUsers();

        assertEquals(before + 1, after);
    }

    @Test
    @DisplayName("selectByEmail 与 updatePasswordById 正确按绑定邮箱查人并更新密码哈希")
    void shouldSelectByEmailAndUpdatePasswordById() {
        authMapper.register(USERNAME, "$2a$10$oldhash", PHONE, EMAIL);

        Users byEmail = authMapper.selectByEmail(EMAIL);
        assertNotNull(byEmail);
        assertEquals(USERNAME, byEmail.getUsername());
        assertEquals("$2a$10$oldhash", byEmail.getPassword_hash());

        int affected = authMapper.updatePasswordById(byEmail.getId(), "$2a$10$newhash");
        assertEquals(1, affected);

        Users updated = authMapper.selectByEmail(EMAIL);
        assertNotNull(updated);
        assertEquals("$2a$10$newhash", updated.getPassword_hash());
    }
}
