package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.config.TurnstileProperties;
import org.leon.authmodule.service.TurnstileVerifyService;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TurnstileVerifyServiceImplTest {

    private TurnstileProperties baseProps() {
        TurnstileProperties props = new TurnstileProperties();
        props.setEnabled(true);
        props.setStrict(false);
        props.setSecret("0x4-test-real-secret-key");
        props.setAllowedHostnames("ezupwork.l2.ink, ezupwork.cn");
        props.setVerifyAction(true);
        props.setFailOpenOnNetworkError(true);
        props.setTimeoutMs(4000);
        return props;
    }

    @Test
    @DisplayName("总开关关闭时直接放行，不触发外网请求")
    void shouldBypassWhenDisabled() {
        TurnstileProperties props = baseProps();
        props.setEnabled(false);
        AtomicBoolean called = new AtomicBoolean(false);
        TurnstileVerifyServiceImpl service = new TurnstileVerifyServiceImpl(props, (url, form, timeout) -> {
            called.set(true);
            return "{}";
        });

        TurnstileVerifyService.VerifyResult result = service.verify("any-token", "login", "203.0.113.10");

        assertTrue(result.passed());
        assertFalse(result.verifiedByCloudflare());
        assertFalse(called.get());
    }

    @Test
    @DisplayName("未配置 Secret Key 时：非严格模式安全旁路，严格模式明确拒绝")
    void shouldHandleMissingSecretAccordingToStrictFlag() {
        TurnstileProperties nonStrict = baseProps();
        nonStrict.setSecret("");
        TurnstileVerifyServiceImpl nonStrictService = new TurnstileVerifyServiceImpl(nonStrict, (u, f, t) -> {
            throw new AssertionError("未配置 secret 时不应发请求");
        });
        TurnstileVerifyService.VerifyResult nonStrictResult = nonStrictService.verify("tok", "login", "203.0.113.1");
        assertTrue(nonStrictResult.passed());
        assertFalse(nonStrictResult.verifiedByCloudflare());

        TurnstileProperties strict = baseProps();
        strict.setSecret("   ");
        strict.setStrict(true);
        TurnstileVerifyServiceImpl strictService = new TurnstileVerifyServiceImpl(strict, (u, f, t) -> {
            throw new AssertionError("未配置 secret 时不应发请求");
        });
        TurnstileVerifyService.VerifyResult strictResult = strictService.verify("tok", "login", "203.0.113.1");
        assertFalse(strictResult.passed());
        assertNotNull(strictResult.errorMessage());
        assertFalse(strictResult.errorMessage().contains("验证码"));
    }

    @Test
    @DisplayName("移动端兼容默认模式（strict=false）：未携带 X-Turnstile-Token（如滑块降级）允许放行")
    void shouldAllowMissingTokenInMobileCompatibleMode() {
        AtomicBoolean called = new AtomicBoolean(false);
        TurnstileVerifyServiceImpl service = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) -> {
            called.set(true);
            return "{}";
        });

        TurnstileVerifyService.VerifyResult result = service.verify(null, "login", "203.0.113.10");

        assertTrue(result.passed());
        assertFalse(result.verifiedByCloudflare());
        assertFalse(called.get());
    }

    @Test
    @DisplayName("严格模式（strict=true）：缺少 X-Turnstile-Token 时拒绝请求")
    void shouldRejectMissingTokenInStrictMode() {
        TurnstileProperties props = baseProps();
        props.setStrict(true);
        TurnstileVerifyServiceImpl service = new TurnstileVerifyServiceImpl(props, (url, form, timeout) -> {
            throw new AssertionError("缺少 token 不应调用 siteverify");
        });

        TurnstileVerifyService.VerifyResult result = service.verify("   ", "login", "203.0.113.10");

        assertFalse(result.passed());
        assertEquals("请先完成人机验证", result.errorMessage());
        assertFalse(result.errorMessage().contains("验证码"));
    }

    @Test
    @DisplayName("携带合法 Token 时向 Cloudflare siteverify 传参并校验 action 与 hostname 后放行")
    void shouldVerifyValidTokenAndCheckActionAndHostname() {
        AtomicReference<String> capturedUrl = new AtomicReference<>();
        AtomicReference<Map<String, Object>> capturedForm = new AtomicReference<>();
        AtomicReference<Integer> capturedTimeout = new AtomicReference<>();

        TurnstileVerifyServiceImpl service = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) -> {
            capturedUrl.set(url);
            capturedForm.set(form);
            capturedTimeout.set(timeout);
            return "{\"success\":true,\"hostname\":\"EZUPWORK.L2.INK\",\"action\":\"login\",\"error-codes\":[]}";
        });

        TurnstileVerifyService.VerifyResult result = service.verify("cf-token-valid-123", "login", "203.0.113.8");

        assertTrue(result.passed());
        assertTrue(result.verifiedByCloudflare());
        assertNull(result.errorMessage());
        assertEquals("https://challenges.cloudflare.com/turnstile/v0/siteverify", capturedUrl.get());
        assertEquals(4000, capturedTimeout.get());
        assertEquals("0x4-test-real-secret-key", capturedForm.get().get("secret"));
        assertEquals("cf-token-valid-123", capturedForm.get().get("response"));
        assertEquals("203.0.113.8", capturedForm.get().get("remoteip"));
    }

    @Test
    @DisplayName("即使在非严格模式下，携带伪造或已失效 Token 也会被严格拦截")
    void shouldRejectForgedAndExpiredTokensEvenInNonStrictMode() {
        TurnstileVerifyServiceImpl forgedService = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) ->
                "{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}");
        TurnstileVerifyService.VerifyResult forgedResult = forgedService.verify("fake-token", "login", "203.0.113.8");
        assertFalse(forgedResult.passed());
        assertEquals("人机验证未通过，请重新验证", forgedResult.errorMessage());
        assertFalse(forgedResult.errorMessage().contains("验证码"));

        TurnstileVerifyServiceImpl expiredService = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) ->
                "{\"success\":false,\"error-codes\":[\"timeout-or-duplicate\"]}");
        TurnstileVerifyService.VerifyResult expiredResult = expiredService.verify("replayed-token", "register", "203.0.113.8");
        assertFalse(expiredResult.passed());
        assertEquals("人机验证已失效，请重新验证", expiredResult.errorMessage());
        assertFalse(expiredResult.errorMessage().contains("验证码"));

        TurnstileVerifyServiceImpl badSecretService = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) ->
                "{\"success\":false,\"error-codes\":[\"invalid-input-secret\"]}");
        TurnstileVerifyService.VerifyResult badSecretResult = badSecretService.verify("any-token", "login", "203.0.113.8");
        assertFalse(badSecretResult.passed());
        assertEquals("人机验证服务配置异常，请稍后重试", badSecretResult.errorMessage());
        assertFalse(badSecretResult.errorMessage().contains("验证码"));
    }

    @Test
    @DisplayName("跨场景复用 Token 或真实密钥返回空 action 时拦截；官方测试密钥空 action 放行")
    void shouldEnforceActionMatchAndAllowCloudflareDummySecret() {
        TurnstileVerifyServiceImpl mismatchService = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) ->
                "{\"success\":true,\"hostname\":\"ezupwork.l2.ink\",\"action\":\"register\"}");
        TurnstileVerifyService.VerifyResult mismatchResult = mismatchService.verify("tok-1", "login", "203.0.113.8");
        assertFalse(mismatchResult.passed());
        assertEquals("人机验证场景不匹配，请重新验证", mismatchResult.errorMessage());
        assertFalse(mismatchResult.errorMessage().contains("验证码"));

        TurnstileVerifyServiceImpl blankActionRealSecret = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) ->
                "{\"success\":true,\"hostname\":\"ezupwork.l2.ink\",\"action\":\"\"}");
        assertFalse(blankActionRealSecret.verify("tok-2", "login", "203.0.113.8").passed());

        TurnstileProperties dummyProps = baseProps();
        dummyProps.setSecret("1x0000000000000000000000000000000AA");
        dummyProps.setAllowedHostnames("");
        TurnstileVerifyServiceImpl dummyService = new TurnstileVerifyServiceImpl(dummyProps, (url, form, timeout) ->
                "{\"success\":true,\"hostname\":\"example.com\",\"action\":\"\"}");
        TurnstileVerifyService.VerifyResult dummyResult = dummyService.verify("XXXX.DUMMY.TOKEN.XXXX", "login", "127.0.0.1");
        assertTrue(dummyResult.passed());
        assertTrue(dummyResult.verifiedByCloudflare());
    }

    @Test
    @DisplayName("非白名单 hostname 返回时拒绝令牌")
    void shouldRejectDisallowedHostname() {
        TurnstileVerifyServiceImpl service = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) ->
                "{\"success\":true,\"hostname\":\"evil.example.com\",\"action\":\"login\"}");

        TurnstileVerifyService.VerifyResult result = service.verify("tok-host", "login", "203.0.113.8");

        assertFalse(result.passed());
        assertEquals("人机验证来源域名不匹配，请刷新页面后重试", result.errorMessage());
        assertFalse(result.errorMessage().contains("验证码"));
    }

    @Test
    @DisplayName("占位令牌伪装或超长令牌在发出外网请求前直接拦截")
    void shouldRejectPlaceholderAndOversizedTokensBeforeHttpCall() {
        TurnstileVerifyServiceImpl service = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) -> {
            throw new AssertionError("非法占位或超长令牌不应触发外网调用");
        });

        assertFalse(service.verify("turnstile-disabled", "login", "203.0.113.8").passed());
        assertFalse(service.verify("slider-fallback:abc123", "login", "203.0.113.8").passed());
        assertFalse(service.verify("a".repeat(2049), "login", "203.0.113.8").passed());
    }

    @Test
    @DisplayName("外网超时或非 JSON 响应：非严格且 failOpen=true 自动降级放行，严格模式或 failOpen=false 拦截")
    void shouldHandleNetworkAndInvalidJsonErrorsByPolicy() {
        TurnstileVerifyServiceImpl failOpenService = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) -> {
            throw new RuntimeException("Connect timed out");
        });
        TurnstileVerifyService.VerifyResult openResult = failOpenService.verify("tok-net", "login", "203.0.113.8");
        assertTrue(openResult.passed());
        assertFalse(openResult.verifiedByCloudflare());

        TurnstileVerifyServiceImpl badJsonFailOpen = new TurnstileVerifyServiceImpl(baseProps(), (url, form, timeout) ->
                "<html>502 Bad Gateway</html>");
        assertTrue(badJsonFailOpen.verify("tok-502", "login", "203.0.113.8").passed());

        TurnstileProperties failClosedProps = baseProps();
        failClosedProps.setFailOpenOnNetworkError(false);
        TurnstileVerifyServiceImpl failClosedService = new TurnstileVerifyServiceImpl(failClosedProps, (url, form, timeout) -> {
            throw new RuntimeException("Connect timed out");
        });
        TurnstileVerifyService.VerifyResult closedResult = failClosedService.verify("tok-net", "login", "203.0.113.8");
        assertFalse(closedResult.passed());
        assertEquals("人机验证服务暂不可用，请稍后重试", closedResult.errorMessage());
        assertFalse(closedResult.errorMessage().contains("验证码"));

        TurnstileProperties strictProps = baseProps();
        strictProps.setStrict(true);
        strictProps.setFailOpenOnNetworkError(true);
        TurnstileVerifyServiceImpl strictService = new TurnstileVerifyServiceImpl(strictProps, (url, form, timeout) -> {
            throw new RuntimeException("Connect timed out");
        });
        assertFalse(strictService.verify("tok-net", "login", "203.0.113.8").passed());
    }
}
