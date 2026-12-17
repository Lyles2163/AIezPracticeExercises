package org.leon.authmodule.config;

/**
 * 认证相关 Redis key 的统一入口。
 * 命名风格对齐 AuthRedisService 已有的 auth: 前缀，便于在 redis-cli 里按前缀排查。
 */
public final class AuthCacheKeys {

    private static final String CAPTCHA_PREFIX = "auth:captcha:";
    private static final String SMS_CODE_PREFIX = "auth:sms:code:";
    private static final String SMS_LIMIT_PREFIX = "auth:sms:limit:";
    private static final String EMAIL_CODE_PREFIX = "auth:email:code:";
    private static final String EMAIL_LIMIT_PREFIX = "auth:email:limit:";
    private static final String EMAIL_SENDING_PREFIX = "auth:email:sending:";
    private static final String EMAIL_DAILY_PREFIX = "auth:email:daily:";
    private static final String EMAIL_IP_PREFIX = "auth:email:ip:";
    private static final String EMAIL_FAIL_PREFIX = "auth:email:fail:";
    private static final String EMAIL_RESET_CODE_PREFIX = "auth:email:reset:code:";
    private static final String EMAIL_RESET_LIMIT_PREFIX = "auth:email:reset:limit:";
    private static final String EMAIL_RESET_SENDING_PREFIX = "auth:email:reset:sending:";
    private static final String EMAIL_RESET_DAILY_PREFIX = "auth:email:reset:daily:";
    private static final String EMAIL_RESET_FAIL_PREFIX = "auth:email:reset:fail:";
    private static final String USER_COUNT_KEY = "auth:stats:user-count";
    private static final String OAUTH_STATE_PREFIX = "auth:oauth:state:";

    private AuthCacheKeys() {
    }

    public static String captchaKey(String captchaKey) {
        return CAPTCHA_PREFIX + captchaKey;
    }

    public static String smsCodeKey(String phone) {
        return SMS_CODE_PREFIX + phone;
    }

    public static String smsLimitKey(String phone) {
        return SMS_LIMIT_PREFIX + phone;
    }

    public static String emailCodeKey(String email) {
        return EMAIL_CODE_PREFIX + email;
    }

    public static String emailLimitKey(String email) {
        return EMAIL_LIMIT_PREFIX + email;
    }

    public static String emailSendingLockKey(String email) {
        return EMAIL_SENDING_PREFIX + email;
    }

    public static String emailDailyKey(String ymd, String email) {
        return EMAIL_DAILY_PREFIX + ymd + ":" + email;
    }

    public static String emailIpLimitKey(String clientIp) {
        return EMAIL_IP_PREFIX + clientIp;
    }

    public static String emailFailKey(String email) {
        return EMAIL_FAIL_PREFIX + email;
    }

    public static String emailResetCodeKey(String email) {
        return EMAIL_RESET_CODE_PREFIX + email;
    }

    public static String emailResetLimitKey(String email) {
        return EMAIL_RESET_LIMIT_PREFIX + email;
    }

    public static String emailResetSendingLockKey(String email) {
        return EMAIL_RESET_SENDING_PREFIX + email;
    }

    public static String emailResetDailyKey(String ymd, String email) {
        return EMAIL_RESET_DAILY_PREFIX + ymd + ":" + email;
    }

    public static String emailResetFailKey(String email) {
        return EMAIL_RESET_FAIL_PREFIX + email;
    }

    public static String userCountKey() {
        return USER_COUNT_KEY;
    }

    /** 第三方 OAuth2 防 CSRF state（一次性消费） */
    public static String oauthStateKey(String provider, String state) {
        return OAUTH_STATE_PREFIX + provider + ":" + state;
    }
}
