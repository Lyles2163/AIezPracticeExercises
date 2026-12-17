package org.leon.authmodule.pojo;

import java.util.Locale;

/**
 * 支持的第三方 OAuth2 登录平台。
 */
public enum OAuthProvider {
    GITHUB("github", "gh_", "GitHub", "OAUTH_GITHUB_CLIENT_ID / OAUTH_GITHUB_CLIENT_SECRET"),
    QQ("qq", "qq_", "QQ", "OAUTH_QQ_APP_ID / OAUTH_QQ_APP_KEY"),
    GOOGLE("google", "gg_", "Google", "OAUTH_GOOGLE_CLIENT_ID / OAUTH_GOOGLE_CLIENT_SECRET"),
    ALIPAY("alipay", "ali_", "支付宝", "OAUTH_ALIPAY_APP_ID / OAUTH_ALIPAY_PRIVATE_KEY"),
    GITEE("gitee", "gt_", "Gitee", "OAUTH_GITEE_CLIENT_ID / OAUTH_GITEE_CLIENT_SECRET");

    private final String code;
    private final String usernamePrefix;
    private final String displayName;
    private final String envHint;

    OAuthProvider(String code, String usernamePrefix, String displayName, String envHint) {
        this.code = code;
        this.usernamePrefix = usernamePrefix;
        this.displayName = displayName;
        this.envHint = envHint;
    }

    public String getCode() {
        return code;
    }

    public String getUsernamePrefix() {
        return usernamePrefix;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getEnvHint() {
        return envHint;
    }

    public static OAuthProvider fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("缺少第三方登录平台标识");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (OAuthProvider provider : values()) {
            if (provider.code.equals(normalized)) {
                return provider;
            }
        }
        throw new IllegalArgumentException("不支持的第三方登录方式: " + raw);
    }
}
