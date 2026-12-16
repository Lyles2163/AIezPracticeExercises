package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.pojo.RegisterRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.pojo.Users;
import org.leon.authmodule.service.EmailCodeService;
import org.leon.authmodule.service.RegisteredUserCountService;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLIntegrityConstraintViolationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 注册链路单元测试：验证邮箱格式与 6 位验证码校验、先验重再消费验证码、写入 email 及唯一索引冲突区分。
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceImplRegisterTest {

    @Mock
    private AuthMapper authMapper;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private EmailCodeService emailCodeService;

    @Mock
    private RegisteredUserCountService registeredUserCountService;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(passwordEncoder);
        ReflectionTestUtils.setField(authService, "AuthMapper", authMapper);
        ReflectionTestUtils.setField(authService, "emailCodeService", emailCodeService);
        ReflectionTestUtils.setField(authService, "registeredUserCountService", registeredUserCountService);
    }

    private RegisterRequest validRequest() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("emailuser01");
        request.setPassword("password123");
        request.setEmail(" User01@163.COM ");
        request.setEmailCode("654321");
        return request;
    }

    private void stubEmailPass(String rawEmail, String normalizedEmail, String code) {
        when(emailCodeService.normalizeEmail(rawEmail)).thenReturn(normalizedEmail);
        when(emailCodeService.isValidEmail(normalizedEmail)).thenReturn(true);
        when(emailCodeService.verifyCode(normalizedEmail, code)).thenReturn(EmailCodeService.VerifyResult.OK);
    }

    private DuplicateKeyException duplicateOn(String indexName) {
        return new DuplicateKeyException(
                "Statement execute failed; SQL [INSERT INTO users_dev ...]",
                new SQLIntegrityConstraintViolationException(
                        "Duplicate entry 'x' for key 'users_dev." + indexName + "'"));
    }

    @Test
    @DisplayName("邮箱验证码通过后注册成功：写库归一后的小写 email 并清用户计数缓存")
    void shouldPersistNormalizedEmailWhenRegisterSucceeds() {
        RegisterRequest req = validRequest();
        stubEmailPass(req.getEmail(), "user01@163.com", "654321");
        when(authMapper.selectByUsername("emailuser01")).thenReturn(null);
        when(authMapper.countByEmail("user01@163.com")).thenReturn(0L);
        when(emailCodeService.consumeCode("user01@163.com", "654321")).thenReturn(true);
        when(passwordEncoder.encode("password123")).thenReturn("$2a$10$encoded");

        Result result = authService.register(req);

        verify(authMapper).register("emailuser01", "$2a$10$encoded", null, "user01@163.com");
        verify(registeredUserCountService).evictCache();
        assertEquals(1, result.getCode());
        assertEquals("注册成功", result.getData());
    }

    @Test
    @DisplayName("邮箱验证码错误或过期时拒绝注册，且不查库、不写库")
    void shouldRejectWhenEmailCodeInvalid() {
        RegisterRequest req = validRequest();
        when(emailCodeService.normalizeEmail(req.getEmail())).thenReturn("user01@163.com");
        when(emailCodeService.isValidEmail("user01@163.com")).thenReturn(true);
        when(emailCodeService.verifyCode("user01@163.com", "654321"))
                .thenReturn(EmailCodeService.VerifyResult.INVALID_OR_EXPIRED);

        Result result = authService.register(req);

        assertEquals(0, result.getCode());
        assertEquals("邮箱验证码错误或已过期", result.getMsg());
        verify(authMapper, never()).selectByUsername(anyString());
        verify(authMapper, never()).register(any(), any(), any(), any());
    }

    @Test
    @DisplayName("验证码错次超限时返回明确提示，要求重新获取")
    void shouldRejectWhenTooManyVerifyAttempts() {
        RegisterRequest req = validRequest();
        when(emailCodeService.normalizeEmail(req.getEmail())).thenReturn("user01@163.com");
        when(emailCodeService.isValidEmail("user01@163.com")).thenReturn(true);
        when(emailCodeService.verifyCode("user01@163.com", "654321"))
                .thenReturn(EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS);

        Result result = authService.register(req);

        assertEquals(0, result.getCode());
        assertEquals("邮箱验证码错误次数过多，请重新获取", result.getMsg());
        verify(emailCodeService, never()).consumeCode(anyString(), anyString());
    }

    @Test
    @DisplayName("用户名已存在时提前返回且不消耗已验证通过的邮箱验证码")
    void shouldPreserveValidEmailCodeWhenUsernameAlreadyExists() {
        RegisterRequest req = validRequest();
        stubEmailPass(req.getEmail(), "user01@163.com", "654321");
        Users existing = new Users();
        existing.setId(9L);
        existing.setUsername("emailuser01");
        when(authMapper.selectByUsername("emailuser01")).thenReturn(existing);

        Result result = authService.register(req);

        assertEquals(0, result.getCode());
        assertEquals("用户名已存在", result.getMsg());
        verify(emailCodeService, never()).consumeCode(anyString(), anyString());
        verify(authMapper, never()).register(any(), any(), any(), any());
    }

    @Test
    @DisplayName("并发写库撞 uk_users_dev_email 时准确回报该邮箱已注册")
    void shouldReportEmailTakenWhenEmailIndexViolated() {
        RegisterRequest req = validRequest();
        stubEmailPass(req.getEmail(), "user01@163.com", "654321");
        when(authMapper.selectByUsername("emailuser01")).thenReturn(null);
        when(authMapper.countByEmail("user01@163.com")).thenReturn(0L);
        when(emailCodeService.consumeCode("user01@163.com", "654321")).thenReturn(true);
        when(passwordEncoder.encode("password123")).thenReturn("$2a$10$encoded");
        doThrow(duplicateOn("uk_users_dev_email"))
                .when(authMapper).register(eq("emailuser01"), eq("$2a$10$encoded"), isNull(), eq("user01@163.com"));

        Result result = authService.register(req);

        assertEquals(0, result.getCode());
        assertEquals("该邮箱已注册", result.getMsg());
        verify(registeredUserCountService, never()).evictCache();
    }

    @Test
    @DisplayName("并发写库撞 uk_users_username 时准确回报用户名已存在")
    void shouldReportUsernameTakenWhenUsernameIndexViolated() {
        RegisterRequest req = validRequest();
        stubEmailPass(req.getEmail(), "user01@163.com", "654321");
        when(authMapper.selectByUsername("emailuser01")).thenReturn(null);
        when(authMapper.countByEmail("user01@163.com")).thenReturn(0L);
        when(emailCodeService.consumeCode("user01@163.com", "654321")).thenReturn(true);
        when(passwordEncoder.encode("password123")).thenReturn("$2a$10$encoded");
        doThrow(duplicateOn("uk_users_username"))
                .when(authMapper).register(eq("emailuser01"), eq("$2a$10$encoded"), isNull(), eq("user01@163.com"));

        Result result = authService.register(req);

        assertEquals(0, result.getCode());
        assertEquals("用户名已存在", result.getMsg());
        verify(registeredUserCountService, never()).evictCache();
    }
}
