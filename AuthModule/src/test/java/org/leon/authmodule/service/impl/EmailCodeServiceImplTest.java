package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.leon.authmodule.config.AuthCacheKeys;
import org.leon.authmodule.config.EmailCodeProperties;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.service.EmailCodeService;
import org.leon.authmodule.service.EmailSender;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mail.MailSendException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailCodeServiceImplTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private AuthMapper authMapper;

    @Mock
    private EmailSender emailSender;

    private EmailCodeProperties properties;
    private EmailCodeServiceImpl service;

    @BeforeEach
    void setUp() {
        properties = new EmailCodeProperties();
        properties.setCodeTtlSeconds(300);
        properties.setCooldownSeconds(60);
        properties.setDailyLimitPerEmail(10);
        properties.setHourlyLimitPerIp(20);
        properties.setMaxVerifyFailures(5);

        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new EmailCodeServiceImpl(redisTemplate, authMapper, emailSender, properties);
    }

    @Test
    @DisplayName("邮箱归一化与格式校验：去空格小写，拒绝非法或连续点号邮箱")
    void validatesAndNormalizesEmails() {
        assertEquals("alice@163.com", service.normalizeEmail("  Alice@163.COM "));
        assertTrue(service.isValidEmail("alice@163.com"));
        assertTrue(service.isValidEmail("a@qq.com"));
        assertTrue(service.isValidEmail("u.name+tag@sub.example.edu.cn"));
        assertFalse(service.isValidEmail(""));
        assertFalse(service.isValidEmail("not-an-email"));
        assertFalse(service.isValidEmail("a..b@163.com"));
        assertFalse(service.isValidEmail("alice@localhost"));
    }

    @Test
    @DisplayName("合法未注册邮箱：发信成功后写 6 位码、60s 冷却、日计数和 IP 计数，并释放并发锁")
    void sendsCodeAndWritesRedisOnlyAfterDeliverySucceeds() {
        String email = "student@qq.com";
        String dailyKey = AuthCacheKeys.emailDailyKey(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE), email);
        String ipKey = AuthCacheKeys.emailIpLimitKey("1.2.3.4");
        String sendingKey = AuthCacheKeys.emailSendingLockKey(email);

        when(authMapper.countByEmail(email)).thenReturn(0L);
        when(redisTemplate.getExpire(AuthCacheKeys.emailLimitKey(email), TimeUnit.SECONDS)).thenReturn(-2L);
        when(redisTemplate.hasKey(AuthCacheKeys.emailLimitKey(email))).thenReturn(false);
        when(valueOps.get(dailyKey)).thenReturn(null);
        when(valueOps.get(ipKey)).thenReturn(null);
        when(valueOps.setIfAbsent(eq(sendingKey), eq("1"), any(Duration.class))).thenReturn(true);
        when(valueOps.increment(dailyKey)).thenReturn(1L);
        when(valueOps.increment(ipKey)).thenReturn(1L);

        Result result = service.sendRegisterCode("  Student@QQ.COM ", "1.2.3.4");

        assertEquals(1, result.getCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.getData();
        assertEquals(60, data.get("cooldownSeconds"));
        assertEquals(300, data.get("expireSeconds"));

        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSender).sendRegisterCode(eq(email), codeCaptor.capture(), eq(5));
        String sentCode = codeCaptor.getValue();
        assertTrue(sentCode.matches("^\\d{6}$"));

        verify(valueOps).set(AuthCacheKeys.emailCodeKey(email), sentCode, Duration.ofSeconds(300));
        verify(valueOps).set(AuthCacheKeys.emailLimitKey(email), "1", Duration.ofSeconds(60));
        verify(redisTemplate).expire(dailyKey, Duration.ofDays(1));
        verify(redisTemplate).expire(ipKey, Duration.ofHours(1));
        verify(redisTemplate).delete(sendingKey);
    }

    @Test
    @DisplayName("已注册邮箱直接拒绝，不浪费 163 发信额度")
    void rejectsAlreadyRegisteredEmail() {
        when(authMapper.countByEmail("taken@163.com")).thenReturn(1L);

        Result result = service.sendRegisterCode("taken@163.com", "127.0.0.1");

        assertEquals(0, result.getCode());
        assertEquals("该邮箱已注册", result.getMsg());
        verify(emailSender, never()).sendRegisterCode(anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("60s 冷却期内返回剩余秒数并拒绝发送")
    void rejectsDuringCooldown() {
        String email = "cool@163.com";
        when(authMapper.countByEmail(email)).thenReturn(0L);
        when(redisTemplate.getExpire(AuthCacheKeys.emailLimitKey(email), TimeUnit.SECONDS)).thenReturn(42L);

        Result result = service.sendRegisterCode(email, "127.0.0.1");

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("42"));
        verify(emailSender, never()).sendRegisterCode(anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("超过单邮箱每日上限或单 IP 每小时上限时拒绝发送")
    void rejectsWhenDailyOrIpLimitReached() {
        String email = "limit@163.com";
        String dailyKey = AuthCacheKeys.emailDailyKey(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE), email);
        when(authMapper.countByEmail(email)).thenReturn(0L);
        when(redisTemplate.getExpire(AuthCacheKeys.emailLimitKey(email), TimeUnit.SECONDS)).thenReturn(-2L);
        when(redisTemplate.hasKey(AuthCacheKeys.emailLimitKey(email))).thenReturn(false);
        when(valueOps.get(dailyKey)).thenReturn("10");

        Result dailyBlocked = service.sendRegisterCode(email, "10.0.0.1");
        assertEquals(0, dailyBlocked.getCode());
        assertTrue(dailyBlocked.getMsg().contains("今日"));

        when(valueOps.get(dailyKey)).thenReturn("2");
        when(valueOps.get(AuthCacheKeys.emailIpLimitKey("10.0.0.1"))).thenReturn("20");
        Result ipBlocked = service.sendRegisterCode(email, "10.0.0.1");
        assertEquals(0, ipBlocked.getCode());
        assertTrue(ipBlocked.getMsg().contains("频繁"));
        verify(emailSender, never()).sendRegisterCode(anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("163 SMTP 发送失败时不写验证码也不锁 60s 冷却，并释放并发锁")
    void doesNotLockCooldownWhenSmtpFails() {
        String email = "fail@163.com";
        String dailyKey = AuthCacheKeys.emailDailyKey(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE), email);
        String sendingKey = AuthCacheKeys.emailSendingLockKey(email);

        when(authMapper.countByEmail(email)).thenReturn(0L);
        when(redisTemplate.getExpire(AuthCacheKeys.emailLimitKey(email), TimeUnit.SECONDS)).thenReturn(-2L);
        when(redisTemplate.hasKey(AuthCacheKeys.emailLimitKey(email))).thenReturn(false);
        when(valueOps.get(dailyKey)).thenReturn(null);
        when(valueOps.get(AuthCacheKeys.emailIpLimitKey("127.0.0.1"))).thenReturn(null);
        when(valueOps.setIfAbsent(eq(sendingKey), eq("1"), any(Duration.class))).thenReturn(true);
        doThrow(new MailSendException("554 DT:SPM"))
                .when(emailSender).sendRegisterCode(eq(email), anyString(), anyInt());

        Result result = service.sendRegisterCode(email, "127.0.0.1");

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("发送失败"));
        verify(valueOps, never()).set(eq(AuthCacheKeys.emailCodeKey(email)), anyString(), any(Duration.class));
        verify(valueOps, never()).set(eq(AuthCacheKeys.emailLimitKey(email)), anyString(), any(Duration.class));
        verify(redisTemplate).delete(sendingKey);
    }

    @Test
    @DisplayName("验证码连续输错达到 5 次立即删除作废，防暴力破解")
    void invalidatesCodeAfterMaxFailures() {
        String email = "brute@163.com";
        String codeKey = AuthCacheKeys.emailCodeKey(email);
        String failKey = AuthCacheKeys.emailFailKey(email);

        when(valueOps.get(codeKey)).thenReturn("123456");
        when(valueOps.increment(failKey)).thenReturn(4L, 5L);

        assertEquals(EmailCodeService.VerifyResult.INVALID_OR_EXPIRED, service.verifyCode(email, "000000"));
        verify(redisTemplate, never()).delete(codeKey);

        assertEquals(EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS, service.verifyCode(email, "000001"));
        verify(redisTemplate).delete(codeKey);
        verify(redisTemplate).delete(failKey);
    }

    @Test
    @DisplayName("verifyCode 命中不删，consumeCode 原子删除且清理失败计数")
    void verifiesWithoutConsumingAndConsumesAtomically() {
        String email = "ok@163.com";
        String codeKey = AuthCacheKeys.emailCodeKey(email);
        when(valueOps.get(codeKey)).thenReturn("888999");
        when(redisTemplate.delete(codeKey)).thenReturn(true, false);

        assertEquals(EmailCodeService.VerifyResult.OK, service.verifyCode(" OK@163.COM ", "888999"));
        verify(redisTemplate, never()).delete(codeKey);

        assertTrue(service.consumeCode(email, "888999"));
        assertFalse(service.consumeCode(email, "888999"));
    }

    @Test
    @DisplayName("重置密码发码：未绑定账号的邮箱直接拒绝，不发信")
    void resetCodeRejectsUnregisteredEmail() {
        when(authMapper.countByEmail("nobody@163.com")).thenReturn(0L);

        Result result = service.sendPasswordResetCode("nobody@163.com", "127.0.0.1");

        assertEquals(0, result.getCode());
        assertEquals("该邮箱未绑定任何账号", result.getMsg());
        verify(emailSender, never()).sendPasswordResetCode(anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("重置密码发码：已绑定邮箱走独立 Redis 命名空间并发送专用重置邮件")
    void resetCodeUsesIsolatedRedisNamespace() {
        String email = "bound@qq.com";
        String dailyKey = AuthCacheKeys.emailResetDailyKey(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE), email);
        String ipKey = AuthCacheKeys.emailIpLimitKey("9.8.7.6");
        String sendingKey = AuthCacheKeys.emailResetSendingLockKey(email);

        when(authMapper.countByEmail(email)).thenReturn(1L);
        when(redisTemplate.getExpire(AuthCacheKeys.emailResetLimitKey(email), TimeUnit.SECONDS)).thenReturn(-2L);
        when(redisTemplate.hasKey(AuthCacheKeys.emailResetLimitKey(email))).thenReturn(false);
        when(valueOps.get(dailyKey)).thenReturn(null);
        when(valueOps.get(ipKey)).thenReturn(null);
        when(valueOps.setIfAbsent(eq(sendingKey), eq("1"), any(Duration.class))).thenReturn(true);
        when(valueOps.increment(dailyKey)).thenReturn(1L);
        when(valueOps.increment(ipKey)).thenReturn(1L);

        Result result = service.sendPasswordResetCode("  Bound@QQ.COM ", "9.8.7.6");

        assertEquals(1, result.getCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.getData();
        assertEquals(60, data.get("cooldownSeconds"));
        assertEquals(300, data.get("expireSeconds"));

        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSender).sendPasswordResetCode(eq(email), codeCaptor.capture(), eq(5));
        String sentCode = codeCaptor.getValue();
        assertTrue(sentCode.matches("^\\d{6}$"));

        verify(valueOps).set(AuthCacheKeys.emailResetCodeKey(email), sentCode, Duration.ofSeconds(300));
        verify(valueOps).set(AuthCacheKeys.emailResetLimitKey(email), "1", Duration.ofSeconds(60));
        verify(valueOps, never()).set(eq(AuthCacheKeys.emailCodeKey(email)), anyString(), any(Duration.class));
        verify(redisTemplate).delete(sendingKey);
    }

    @Test
    @DisplayName("重置密码验证码校验与消费与注册验证码严格隔离，连续错 5 次作废")
    void resetCodeVerifiesConsumesAndInvalidatesIndependently() {
        String email = "reset@163.com";
        String resetCodeKey = AuthCacheKeys.emailResetCodeKey(email);
        String resetFailKey = AuthCacheKeys.emailResetFailKey(email);

        when(valueOps.get(resetCodeKey)).thenReturn("246810");
        when(valueOps.increment(resetFailKey)).thenReturn(5L);

        assertEquals(EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS,
                service.verifyPasswordResetCode(email, "000000"));
        verify(redisTemplate).delete(resetCodeKey);
        verify(redisTemplate).delete(resetFailKey);

        when(redisTemplate.delete(resetCodeKey)).thenReturn(true, false);
        assertEquals(EmailCodeService.VerifyResult.OK,
                service.verifyPasswordResetCode(" RESET@163.COM ", "246810"));
        assertTrue(service.consumePasswordResetCode(email, "246810"));
        assertFalse(service.consumePasswordResetCode(email, "246810"));
    }
}
