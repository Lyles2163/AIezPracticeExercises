package org.leon.authmodule.config;

import lombok.Data;
import org.leon.authmodule.pojo.OAuthProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * 第三方 OAuth2（GitHub / Google / QQ 互联 / 支付宝）登录配置。
 * clientSecret / 应用私钥仅通过环境变量或本地 gitignored 的 config/local.properties 注入，绝不入库。
 */
@Data
@Component
@ConfigurationProperties(prefix = "auth.oauth")
public class OAuthProperties {

    /** 全局 mock 开关（本地未申请密钥时设为 true，全部平台走本地模拟回调） */
    private boolean mock = false;

    /** 防 CSRF state 在 Redis 中的有效期（秒） */
    private int stateTtlSeconds = 300;

    private ProviderConfig github = new ProviderConfig("http://localhost:5173/oauth/callback/github");

    private ProviderConfig qq = new ProviderConfig("http://localhost:5173/oauth/callback/qq");

    private ProviderConfig google = new ProviderConfig("http://localhost:5173/oauth/callback/google");

    private ProviderConfig alipay = new ProviderConfig("http://localhost:5173/oauth/callback/alipay");

    private ProviderConfig gitee = new ProviderConfig("http://localhost:5173/oauth/callback/gitee");

    public ProviderConfig configOf(OAuthProvider provider) {
        return switch (provider) {
            case GITHUB -> github;
            case QQ -> qq;
            case GOOGLE -> google;
            case ALIPAY -> alipay;
            case GITEE -> gitee;
        };
    }

    public boolean isMockEnabled(OAuthProvider provider) {
        return mock || configOf(provider).isMock();
    }

    @Data
    public static class ProviderConfig {

        private String clientId = "";
        private String clientSecret = "";
        private String redirectUri = "";
        /** 单平台本地 mock 开关，便于已配好真实 GitHub 的同时独立模拟测试尚未拿到密钥的平台 */
        private boolean mock = false;
        /** 是否使用平台沙箱环境（主要用于支付宝开放平台沙箱联调） */
        private boolean sandbox = false;

        public ProviderConfig() {
        }

        public ProviderConfig(String defaultRedirectUri) {
            this.redirectUri = defaultRedirectUri;
        }

        public List<String> allowedRedirectUris() {
            if (redirectUri == null || redirectUri.isBlank()) {
                return List.of();
            }
            return Arrays.stream(redirectUri.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }

        public String resolveRedirectUri(String requested) {
            List<String> allowed = allowedRedirectUris();
            if (allowed.isEmpty()) {
                return "";
            }
            if (requested == null || requested.isBlank()) {
                return allowed.get(0);
            }
            String trimmed = requested.trim();
            if (!allowed.contains(trimmed)) {
                throw new IllegalArgumentException("不被允许的第三方回调地址: " + trimmed);
            }
            return trimmed;
        }

        public ProviderConfig withRedirectUri(String targetRedirectUri) {
            ProviderConfig copy = new ProviderConfig();
            copy.setClientId(this.clientId);
            copy.setClientSecret(this.clientSecret);
            copy.setRedirectUri(targetRedirectUri);
            copy.setMock(this.mock);
            copy.setSandbox(this.sandbox);
            return copy;
        }

        public boolean isConfigured() {
            return clientId != null && !clientId.isBlank()
                    && clientSecret != null && !clientSecret.isBlank()
                    && !allowedRedirectUris().isEmpty();
        }
    }
}
