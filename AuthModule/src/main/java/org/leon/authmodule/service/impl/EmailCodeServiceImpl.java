package org.leon.authmodule.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.config.AuthCacheKeys;
import org.leon.authmodule.config.EmailCodeProperties;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.service.EmailCodeService;
import org.leon.authmodule.service.EmailSender;
import org.leon.authmodule.pojo.Result;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Slf4j
@Service
public class EmailCodeServiceImpl implements EmailCodeService {

    private static final int MAX_EMAIL_LENGTH = 128;
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[a-z0-9](?:[a-z0-9._%+-]{0,62}[a-z0-9])?@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$");
    private static final Pattern CODE_PATTERN = Pattern.compile("^\\d{6}$");
    private static final DateTimeFormatter YMD_FORMATTER = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Duration SENDING_LOCK_TTL = Duration.ofSeconds(10);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final AuthMapper authMapper;
    private final EmailSender emailSender;
    private final EmailCodeProperties properties;

    public EmailCodeServiceImpl(
            StringRedisTemplate redisTemplate,
            AuthMapper authMapper,
            EmailSender emailSender,
            EmailCodeProperties properties) {
        this.redisTemplate = redisTemplate;
        this.authMapper = authMapper;
        this.emailSender = emailSender;
        this.properties = properties;
    }

    @Override
    public String normalizeEmail(String rawEmail) {
        if (rawEmail == null) {
            return "";
        }
        return rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    public boolean isValidEmail(String normalizedEmail) {
        if (normalizedEmail == null || normalizedEmail.isEmpty() || normalizedEmail.length() > MAX_EMAIL_LENGTH) {
            return false;
        }
        if (normalizedEmail.contains("..")) {
            return false;
        }
        return EMAIL_PATTERN.matcher(normalizedEmail).matches();
    }

    @Override
    public Result sendRegisterCode(String rawEmail, String clientIp) {
        String email = normalizeEmail(rawEmail);
        if (!isValidEmail(email)) {
            return Result.error("请输入有效的邮箱地址");
        }
        if (authMapper.countByEmail(email) > 0) {
            return Result.error("该邮箱已注册");
        }
        return sendCodeWithKeys(
                email,
                clientIp,
                AuthCacheKeys.emailCodeKey(email),
                AuthCacheKeys.emailLimitKey(email),
                AuthCacheKeys.emailSendingLockKey(email),
                AuthCacheKeys.emailDailyKey(LocalDate.now().format(YMD_FORMATTER), email),
                AuthCacheKeys.emailFailKey(email),
                false);
    }

    @Override
    public Result sendPasswordResetCode(String rawEmail, String clientIp) {
        String email = normalizeEmail(rawEmail);
        if (!isValidEmail(email)) {
            return Result.error("请输入有效的邮箱地址");
        }
        if (authMapper.countByEmail(email) <= 0) {
            return Result.error("该邮箱未绑定任何账号");
        }
        return sendCodeWithKeys(
                email,
                clientIp,
                AuthCacheKeys.emailResetCodeKey(email),
                AuthCacheKeys.emailResetLimitKey(email),
                AuthCacheKeys.emailResetSendingLockKey(email),
                AuthCacheKeys.emailResetDailyKey(LocalDate.now().format(YMD_FORMATTER), email),
                AuthCacheKeys.emailResetFailKey(email),
                true);
    }

    private Result sendCodeWithKeys(
            String email,
            String clientIp,
            String codeKey,
            String limitKey,
            String sendingKey,
            String dailyKey,
            String failKey,
            boolean passwordReset) {
        Long remainCooldown = redisTemplate.getExpire(limitKey, TimeUnit.SECONDS);
        if (remainCooldown != null && remainCooldown > 0) {
            return Result.error("验证码发送过于频繁，请 " + remainCooldown + " 秒后再试");
        }
        if (Boolean.TRUE.equals(redisTemplate.hasKey(limitKey))) {
            return Result.error("验证码发送过于频繁，请稍后再试");
        }

        long dailyCount = parseCount(redisTemplate.opsForValue().get(dailyKey));
        if (dailyCount >= properties.getDailyLimitPerEmail()) {
            return Result.error("该邮箱今日发送验证码次数已达上限，请明天再试");
        }

        String cleanIp = normalizeIp(clientIp);
        String ipKey = cleanIp == null ? null : AuthCacheKeys.emailIpLimitKey(cleanIp);
        if (ipKey != null) {
            long ipCount = parseCount(redisTemplate.opsForValue().get(ipKey));
            if (ipCount >= properties.getHourlyLimitPerIp()) {
                return Result.error("当前网络请求过于频繁，请稍后再试");
            }
        }

        Boolean locked = redisTemplate.opsForValue().setIfAbsent(sendingKey, "1", SENDING_LOCK_TTL);
        if (!Boolean.TRUE.equals(locked)) {
            return Result.error("验证码正在发送中，请勿重复点击");
        }

        try {
            int codeTtlSeconds = Math.max(60, properties.getCodeTtlSeconds());
            int cooldownSeconds = Math.max(10, properties.getCooldownSeconds());
            int expireMinutes = Math.max(1, (int) Math.ceil(codeTtlSeconds / 60.0));

            String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
            if (passwordReset) {
                emailSender.sendPasswordResetCode(email, code, expireMinutes);
            } else {
                emailSender.sendRegisterCode(email, code, expireMinutes);
            }

            // 发信成功后再写验证码、冷却与计数，确保 SMTP 异常或退信时不把用户锁进 60s 冷却
            redisTemplate.opsForValue().set(codeKey, code, Duration.ofSeconds(codeTtlSeconds));
            redisTemplate.delete(failKey);
            redisTemplate.opsForValue().set(limitKey, "1", Duration.ofSeconds(cooldownSeconds));

            Long newDaily = redisTemplate.opsForValue().increment(dailyKey);
            if (newDaily != null && newDaily == 1L) {
                redisTemplate.expire(dailyKey, Duration.ofDays(1));
            }
            if (ipKey != null) {
                Long newIpCount = redisTemplate.opsForValue().increment(ipKey);
                if (newIpCount != null && newIpCount == 1L) {
                    redisTemplate.expire(ipKey, Duration.ofHours(1));
                }
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("cooldownSeconds", cooldownSeconds);
            payload.put("expireSeconds", codeTtlSeconds);
            return Result.success(payload);
        } catch (IllegalStateException e) {
            log.warn("[邮箱验证码] 邮件配置未就绪: {}", e.getMessage());
            return Result.error(e.getMessage());
        } catch (Exception e) {
            log.error("[邮箱验证码] 163 SMTP 发送失败 to={} ip={} reset={}", maskEmail(email), cleanIp, passwordReset, e);
            return Result.error("验证码邮件发送失败，请检查邮箱地址或稍后重试");
        } finally {
            redisTemplate.delete(sendingKey);
        }
    }

    @Override
    public VerifyResult verifyCode(String rawEmail, String rawCode) {
        String email = normalizeEmail(rawEmail);
        return verifyWithKeys(email, rawCode, AuthCacheKeys.emailCodeKey(email), AuthCacheKeys.emailFailKey(email));
    }

    @Override
    public boolean consumeCode(String rawEmail, String rawCode) {
        String email = normalizeEmail(rawEmail);
        return consumeWithKeys(email, rawCode, AuthCacheKeys.emailCodeKey(email), AuthCacheKeys.emailFailKey(email));
    }

    @Override
    public VerifyResult verifyPasswordResetCode(String rawEmail, String rawCode) {
        String email = normalizeEmail(rawEmail);
        return verifyWithKeys(
                email, rawCode, AuthCacheKeys.emailResetCodeKey(email), AuthCacheKeys.emailResetFailKey(email));
    }

    @Override
    public boolean consumePasswordResetCode(String rawEmail, String rawCode) {
        String email = normalizeEmail(rawEmail);
        return consumeWithKeys(
                email, rawCode, AuthCacheKeys.emailResetCodeKey(email), AuthCacheKeys.emailResetFailKey(email));
    }

    private VerifyResult verifyWithKeys(String email, String rawCode, String codeKey, String failKey) {
        String code = rawCode == null ? "" : rawCode.trim();
        if (!isValidEmail(email) || !CODE_PATTERN.matcher(code).matches()) {
            return VerifyResult.INVALID_OR_EXPIRED;
        }

        String expected = redisTemplate.opsForValue().get(codeKey);
        if (expected == null) {
            return VerifyResult.INVALID_OR_EXPIRED;
        }

        if (!expected.equals(code)) {
            Long failures = redisTemplate.opsForValue().increment(failKey);
            if (failures != null && failures == 1L) {
                redisTemplate.expire(failKey, Duration.ofSeconds(Math.max(60, properties.getCodeTtlSeconds())));
            }
            int maxFailures = Math.max(1, properties.getMaxVerifyFailures());
            if (failures != null && failures >= maxFailures) {
                redisTemplate.delete(codeKey);
                redisTemplate.delete(failKey);
                return VerifyResult.TOO_MANY_ATTEMPTS;
            }
            return VerifyResult.INVALID_OR_EXPIRED;
        }

        return VerifyResult.OK;
    }

    private boolean consumeWithKeys(String email, String rawCode, String codeKey, String failKey) {
        String code = rawCode == null ? "" : rawCode.trim();
        if (!isValidEmail(email) || !CODE_PATTERN.matcher(code).matches()) {
            return false;
        }

        String stored = redisTemplate.opsForValue().get(codeKey);
        if (stored == null || !stored.equals(code)) {
            return false;
        }
        boolean deleted = Boolean.TRUE.equals(redisTemplate.delete(codeKey));
        if (deleted) {
            redisTemplate.delete(failKey);
        }
        return deleted;
    }

    private static long parseCount(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static String normalizeIp(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) {
            return null;
        }
        return rawIp.trim();
    }

    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***" + (at >= 0 ? email.substring(at) : "");
        }
        int keep = Math.min(2, at);
        return email.substring(0, keep) + "***" + email.substring(at);
    }
}
