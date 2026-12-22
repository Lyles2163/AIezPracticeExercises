package org.leon.authmodule.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Cloudflare Turnstile 服务端 siteverify 校验配置。
 * <p>
 * Secret Key 严禁明文入库，仅通过环境变量（TURNSTILE_SECRET）、Nacos 或本地 gitignored 的 config/local.properties 注入。
 * 默认启用「移动端兼容策略（strict=false）」：携带 X-Turnstile-Token 时严格向 Cloudflare 验签，拦截伪造/重放/跨场景令牌；
 * 未携带 Token 时（例如手机端 Turnstile 异常自动降级到滑块拼图，或纯 IP 调试）放行并交由图形码/邮箱验证码与 Nginx 限流兜底。
 */
@Data
@Component
@ConfigurationProperties(prefix = "auth.turnstile")
public class TurnstileProperties {

    /** 服务端 Turnstile 校验总开关 */
    private boolean enabled = true;

    /**
     * 是否强制要求请求必须携带有效 X-Turnstile-Token。
     * false（默认，推荐移动端兼容）：有 Token 必验，无 Token 走既有图形码/邮箱码兜底；
     * true（严格模式）：缺少 Token 直接拦截。
     */
    private boolean strict = false;

    /** Cloudflare Turnstile Secret Key（通过 TURNSTILE_SECRET 注入，为空时非严格模式静默旁路） */
    private String secret = "";

    /** Cloudflare siteverify 接口地址 */
    private String verifyUrl = "https://challenges.cloudflare.com/turnstile/v0/siteverify";

    /**
     * 允许签发 Token 的域名白名单（英文逗号分隔，如 ezupwork.l2.ink,ezupwork.cn）。
     * 留空时不额外校验 hostname 字段，便于多域名与本地调试。
     */
    private String allowedHostnames = "";

    /** 是否校验 siteverify 返回的 action 与目标接口一致（login / register / password-reset） */
    private boolean verifyAction = true;

    /**
     * 服务端请求 Cloudflare siteverify 遇到网络超时/不可达时是否放行（仅在 strict=false 下生效）。
     * 默认 true，避免国内机房到 Cloudflare 偶发网络抖动导致全站登录不可用。
     */
    private boolean failOpenOnNetworkError = true;

    /** 调用 Cloudflare siteverify 的 HTTP 超时时间（毫秒） */
    private int timeoutMs = 5000;

    public boolean isSecretConfigured() {
        return secret != null && !secret.isBlank();
    }

    public List<String> allowedHostnameList() {
        if (allowedHostnames == null || allowedHostnames.isBlank()) {
            return List.of();
        }
        return Arrays.stream(allowedHostnames.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .toList();
    }

    public boolean isHostnameAllowed(String hostname) {
        List<String> allowed = allowedHostnameList();
        if (allowed.isEmpty()) {
            return true;
        }
        if (hostname == null || hostname.isBlank()) {
            return false;
        }
        return allowed.contains(hostname.trim().toLowerCase(Locale.ROOT));
    }
}
