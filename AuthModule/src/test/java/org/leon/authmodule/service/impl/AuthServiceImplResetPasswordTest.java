package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.pojo.ResetPasswordRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.pojo.Users;
import org.leon.authmodule.service.AuthRedisService;
import org.leon.authmodule.service.EmailCodeService;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 忘记密码（邮箱验证码重置）单元测试。
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceImplResetPasswordTest {

    @Mock
    private AuthMapper authMapper;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private EmailCodeService emailCodeService;

    @Mock
    private AuthRedisService authRedisService;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(passwordEncoder);
        ReflectionTestUtils.setField(authService, "AuthMapper", authMapper);
        ReflectionTestUtils.setField(authService, "emailCodeService", emailCodeService);
        ReflectionTestUtils.setField(authService, "authRedisService", authRedisService);
    }

    private ResetPasswordRequest validRequest() {
        ResetPasswordRequest req = new ResetPasswordRequest();
        req.setEmail("  Alice@QQ.COM ");
        req.setEmailCode("654321");
        req.setNewPassword("NewPass_2026");
        return req;
    }

    @Test
    @DisplayName("邮箱与重置验证码校验通过后：更新 BCrypt 密码、消费验证码、清理旧会话并返回用户名")
    void resetsPasswordAndInvalidatesExistingSession() {
        ResetPasswordRequest req = validRequest();
        Users user = new Users();
        user.setId(10L);
        user.setUsername("test918");
        user.setEmail("alice@qq.com");
        user.setStatus(1);

        when(emailCodeService.normalizeEmail(req.getEmail())).thenReturn("alice@qq.com");
        when(emailCodeService.isValidEmail("alice@qq.com")).thenReturn(true);
        when(emailCodeService.verifyPasswordResetCode("alice@qq.com", "654321"))
                .thenReturn(EmailCodeService.VerifyResult.OK);
        when(authMapper.selectByEmail("alice@qq.com")).thenReturn(user);
        when(emailCodeService.consumePasswordResetCode("alice@qq.com", "654321")).thenReturn(true);
        when(passwordEncoder.encode("NewPass_2026")).thenReturn("$2a$10$newHash");
        when(authMapper.updatePasswordById(10L, "$2a$10$newHash")).thenReturn(1);

        Result result = authService.resetPasswordByEmail(req);

        assertEquals(1, result.getCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.getData();
        assertEquals("test918", data.get("username"));
        verify(authMapper).updatePasswordById(10L, "$2a$10$newHash");
        verify(authRedisService).deleteLoginInfo(10L);
    }

    @Test
    @DisplayName("新密码长度不满足 8-64 位时直接拒绝，不校验也不消费验证码")
    void rejectsWeakPasswordBeforeVerifyingCode() {
        ResetPasswordRequest req = validRequest();
        req.setNewPassword("1234567");
        when(emailCodeService.normalizeEmail(req.getEmail())).thenReturn("alice@qq.com");
        when(emailCodeService.isValidEmail("alice@qq.com")).thenReturn(true);

        Result result = authService.resetPasswordByEmail(req);

        assertEquals(0, result.getCode());
        assertEquals("新密码长度需为 8-64 位", result.getMsg());
        verify(emailCodeService, never()).verifyPasswordResetCode(anyString(), anyString());
        verify(authMapper, never()).updatePasswordById(anyLong(), anyString());
    }

    @Test
    @DisplayName("重置验证码错误、过期或超限时拒绝更新密码")
    void rejectsInvalidOrLockedResetCode() {
        ResetPasswordRequest req = validRequest();
        when(emailCodeService.normalizeEmail(req.getEmail())).thenReturn("alice@qq.com");
        when(emailCodeService.isValidEmail("alice@qq.com")).thenReturn(true);
        when(emailCodeService.verifyPasswordResetCode("alice@qq.com", "654321"))
                .thenReturn(EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS);

        Result locked = authService.resetPasswordByEmail(req);
        assertEquals(0, locked.getCode());
        assertEquals("邮箱验证码错误次数过多，请重新获取", locked.getMsg());

        when(emailCodeService.verifyPasswordResetCode("alice@qq.com", "654321"))
                .thenReturn(EmailCodeService.VerifyResult.INVALID_OR_EXPIRED);

        Result invalid = authService.resetPasswordByEmail(req);
        assertEquals(0, invalid.getCode());
        assertEquals("邮箱验证码错误或已过期", invalid.getMsg());
        verify(authMapper, never()).updatePasswordById(anyLong(), anyString());
    }

    @Test
    @DisplayName("邮箱未绑定账号或数据库更新影响行数为 0 时拒绝成功")
    void rejectsUnknownEmailOrZeroRowsUpdated() {
        ResetPasswordRequest req = validRequest();
        when(emailCodeService.normalizeEmail(req.getEmail())).thenReturn("alice@qq.com");
        when(emailCodeService.isValidEmail("alice@qq.com")).thenReturn(true);
        when(emailCodeService.verifyPasswordResetCode("alice@qq.com", "654321"))
                .thenReturn(EmailCodeService.VerifyResult.OK);
        when(authMapper.selectByEmail("alice@qq.com")).thenReturn(null);

        Result missing = authService.resetPasswordByEmail(req);
        assertEquals(0, missing.getCode());
        assertEquals("该邮箱未绑定任何账号", missing.getMsg());
        verify(emailCodeService, never()).consumePasswordResetCode(anyString(), anyString());

        Users user = new Users();
        user.setId(10L);
        user.setUsername("test918");
        user.setStatus(1);
        when(authMapper.selectByEmail("alice@qq.com")).thenReturn(user);
        when(emailCodeService.consumePasswordResetCode("alice@qq.com", "654321")).thenReturn(true);
        when(passwordEncoder.encode("NewPass_2026")).thenReturn("$2a$10$newHash");
        when(authMapper.updatePasswordById(10L, "$2a$10$newHash")).thenReturn(0);

        Result failedWrite = authService.resetPasswordByEmail(req);
        assertEquals(0, failedWrite.getCode());
        verify(authRedisService, never()).deleteLoginInfo(anyLong());
    }
}
