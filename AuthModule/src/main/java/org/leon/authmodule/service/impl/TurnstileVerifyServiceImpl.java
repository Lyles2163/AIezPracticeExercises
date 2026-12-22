package org.leon.authmodule.service.impl;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.config.TurnstileProperties;
import org.leon.authmodule.service.TurnstileVerifyService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cloudflare Turnstile 服务端 siteverify 实现。
 * <p>
 * 校验策略（优先保证移动端可用，同时阻断伪造/重放 Token）：
 * <ul>
 *   <li>若携带 {@code X-Turnstile-Token}：严格调用 Cloudflare {@code siteverify}，校验 {@code success}、{@code action} 与可选 {@code hostname} 白名单；</li>
 *   <li>若未携带 {@code X-Turnstile-Token}：在默认非严格模式（{@code strict=false}）下放行，由既有图形码/邮箱码与 Nginx 限流兜底；严格模式（{@code strict=true}）直接拦截；</li>
 *   <li>所有拒绝文案统一使用「人机验证...」而非「验证码」，避免误触发前端邮箱验证码输入框抖动清空。</li>
 * </ul>
 */
@Slf4j
@Service
public class TurnstileVerifyServiceImpl implements TurnstileVerifyService {

    private static final int MAX_TOKEN_LENGTH = 2048;
    private static final String DEFAULT_VERIFY_URL = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
    private static final String LOCAL_BYPASS_TOKEN = "turnstile-disabled";
    private static final String SLIDER_FALLBACK_PREFIX = "slider-fallback:";
    /** Cloudflare 官方文档提供的始终通过测试密钥（返回空 action 与 example.com） */
    private static final String CLOUDFLARE_DUMMY_PASS_SECRET = "1x0000000000000000000000000000000AA";

    @FunctionalInterface
    interface SiteVerifyExecutor {
        String postForm(String url, Map<String, Object> form, int timeoutMs);
    }

    private final TurnstileProperties properties;
    private final SiteVerifyExecutor siteVerifyExecutor;
    private final AtomicBoolean missingSecretWarned = new AtomicBoolean(false);

    @Autowired
    public TurnstileVerifyServiceImpl(TurnstileProperties properties) {
        this(properties, (url, form, timeoutMs) -> {
            HttpRequest request = HttpRequest.post(url)
                    .timeout(timeoutMs)
                    .header("Accept", "application/json")
                    .form(form);
            try (HttpResponse response = request.execute()) {
                int status = response.getStatus();
                if (status < 200 || status >= 300) {
                    throw new IllegalStateException("Cloudflare siteverify HTTP " + status);
                }
                return response.body();
            }
        });
    }

    TurnstileVerifyServiceImpl(TurnstileProperties properties, SiteVerifyExecutor siteVerifyExecutor) {
        this.properties = properties;
        this.siteVerifyExecutor = siteVerifyExecutor;
    }

    @Override
    public VerifyResult verify(String token, String expectedAction, String clientIp) {
        if (!properties.isEnabled()) {
            return VerifyResult.passedBypassed();
        }

        if (!properties.isSecretConfigured()) {
            if (missingSecretWarned.compareAndSet(false, true)) {
                log.warn("[Turnstile] auth.turnstile.secret 未配置（strict={}），请在环境变量或 Nacos 中配置 TURNSTILE_SECRET",
                        properties.isStrict());
            }
            if (properties.isStrict()) {
                return VerifyResult.rejected("人机验证配置未就绪，请联系管理员");
            }
            return VerifyResult.passedBypassed();
        }

        String trimmedToken = trimToEmpty(token);
        if (trimmedToken.isEmpty()) {
            if (properties.isStrict()) {
                log.info("[Turnstile] 严格模式拒绝缺失令牌请求 action={} ip={}", expectedAction, clientIp);
                return VerifyResult.rejected("请先完成人机验证");
            }
            log.debug("[Turnstile] 非严格模式放行未携带令牌请求（移动端滑块降级或纯 IP 访问） action={} ip={}",
                    expectedAction, clientIp);
            return VerifyResult.passedBypassed();
        }

        if (trimmedToken.length() > MAX_TOKEN_LENGTH) {
            log.warn("[Turnstile] 拒绝超长令牌 length={} action={} ip={}", trimmedToken.length(), expectedAction, clientIp);
            return VerifyResult.rejected("人机验证令牌格式无效，请重试");
        }

        if (LOCAL_BYPASS_TOKEN.equals(trimmedToken) || trimmedToken.startsWith(SLIDER_FALLBACK_PREFIX)) {
            log.warn("[Turnstile] 拒绝客户端占位令牌伪装请求头 action={} ip={}", expectedAction, clientIp);
            return VerifyResult.rejected("人机验证令牌无效，请重试");
        }

        String secret = properties.getSecret().trim();
        String verifyUrl = trimToEmpty(properties.getVerifyUrl()).isEmpty()
                ? DEFAULT_VERIFY_URL
                : properties.getVerifyUrl().trim();
        int timeoutMs = properties.getTimeoutMs() > 0 ? properties.getTimeoutMs() : 5000;

        Map<String, Object> form = new LinkedHashMap<>();
        form.put("secret", secret);
        form.put("response", trimmedToken);
        String normalizedIp = trimToEmpty(clientIp);
        if (!normalizedIp.isEmpty()) {
            form.put("remoteip", normalizedIp);
        }

        String rawBody;
        try {
            rawBody = siteVerifyExecutor.postForm(verifyUrl, form, timeoutMs);
        } catch (Exception e) {
            log.warn("[Turnstile] 调用 siteverify 失败 action={} ip={} strict={} failOpen={} err={}",
                    expectedAction, normalizedIp, properties.isStrict(), properties.isFailOpenOnNetworkError(), e.getMessage());
            if (properties.isFailOpenOnNetworkError() && !properties.isStrict()) {
                return VerifyResult.passedBypassed();
            }
            return VerifyResult.rejected("人机验证服务暂不可用，请稍后重试");
        }

        JSONObject payload = parseJsonSafely(rawBody);
        if (payload == null) {
            log.warn("[Turnstile] siteverify 返回非 JSON 响应 action={} ip={} strict={} failOpen={}",
                    expectedAction, normalizedIp, properties.isStrict(), properties.isFailOpenOnNetworkError());
            if (properties.isFailOpenOnNetworkError() && !properties.isStrict()) {
                return VerifyResult.passedBypassed();
            }
            return VerifyResult.rejected("人机验证服务响应异常，请稍后重试");
        }

        if (!Boolean.TRUE.equals(payload.getBool("success"))) {
            List<String> errorCodes = extractErrorCodes(payload);
            if (errorCodes.contains("invalid-input-secret") || errorCodes.contains("missing-input-secret")) {
                log.error("[Turnstile] Secret Key 无效或缺失，请核对 TURNSTILE_SECRET！errorCodes={} action={}",
                        errorCodes, expectedAction);
                return VerifyResult.rejected("人机验证服务配置异常，请稍后重试");
            }
            if (errorCodes.contains("timeout-or-duplicate")) {
                log.info("[Turnstile] 令牌已过期或重复使用 action={} ip={} errorCodes={}",
                        expectedAction, normalizedIp, errorCodes);
                return VerifyResult.rejected("人机验证已失效，请重新验证");
            }
            log.info("[Turnstile] 校验未通过 action={} ip={} errorCodes={}",
                    expectedAction, normalizedIp, errorCodes);
            return VerifyResult.rejected("人机验证未通过，请重新验证");
        }

        String normalizedExpectedAction = trimToEmpty(expectedAction);
        if (properties.isVerifyAction() && !normalizedExpectedAction.isEmpty()) {
            String actualAction = trimToEmpty(payload.getStr("action"));
            boolean allowEmptyForDummySecret = actualAction.isEmpty() && CLOUDFLARE_DUMMY_PASS_SECRET.equals(secret);
            if (!allowEmptyForDummySecret && !normalizedExpectedAction.equals(actualAction)) {
                log.warn("[Turnstile] 拒绝场景不匹配令牌 expectedAction={} actualAction={} ip={}",
                        normalizedExpectedAction, actualAction, normalizedIp);
                return VerifyResult.rejected("人机验证场景不匹配，请重新验证");
            }
        }

        String actualHostname = trimToEmpty(payload.getStr("hostname"));
        if (!properties.isHostnameAllowed(actualHostname)) {
            log.warn("[Turnstile] 拒绝非白名单域名令牌 hostname={} allowed={} action={} ip={}",
                    actualHostname, properties.allowedHostnameList(), normalizedExpectedAction, normalizedIp);
            return VerifyResult.rejected("人机验证来源域名不匹配，请刷新页面后重试");
        }

        log.debug("[Turnstile] 校验通过 action={} hostname={} ip={}",
                normalizedExpectedAction, actualHostname, normalizedIp);
        return VerifyResult.passedVerified();
    }

    private static JSONObject parseJsonSafely(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!trimmed.startsWith("{") || !JSONUtil.isTypeJSONObject(trimmed)) {
            return null;
        }
        try {
            JSONObject obj = JSONUtil.parseObj(trimmed);
            return (obj.get("success") instanceof Boolean) ? obj : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> extractErrorCodes(JSONObject payload) {
        JSONArray array = payload.getJSONArray("error-codes");
        if (array == null || array.isEmpty()) {
            return List.of();
        }
        List<String> codes = new ArrayList<>(array.size());
        for (Object item : array) {
            if (item != null) {
                String code = String.valueOf(item).trim();
                if (!code.isEmpty()) {
                    codes.add(code);
                }
            }
        }
        return codes;
    }

    private static String trimToEmpty(String raw) {
        return raw == null ? "" : raw.trim();
    }
}
