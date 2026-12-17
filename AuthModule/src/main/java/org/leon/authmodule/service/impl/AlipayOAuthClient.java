package org.leon.authmodule.service.impl;

import cn.hutool.http.HttpRequest;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;
import org.leon.authmodule.service.OAuthProviderClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * 支付宝开放平台 OAuth 2.0 客户端（网页/移动应用，同时支持正式环境与沙箱环境）。
 * 直接使用 JDK 21 原生 SHA256withRSA（RSA2）签名，免引入重型 SDK；
 * 同时兼容新版 open_id 与旧版 user_id。
 */
@Slf4j
@Component
public class AlipayOAuthClient implements OAuthProviderClient {

    private static final String PROD_AUTHORIZE_URL = "https://openauth.alipay.com/oauth2/publicAppAuthorize.htm";
    private static final String SANDBOX_AUTHORIZE_URL = "https://openauth-sandbox.dl.alipaydev.com/oauth2/publicAppAuthorize.htm";
    private static final String PROD_GATEWAY_URL = "https://openapi.alipay.com/gateway.do?charset=utf-8";
    private static final String SANDBOX_GATEWAY_URL = "https://openapi-sandbox.dl.alipaydev.com/gateway.do?charset=utf-8";
    private static final DateTimeFormatter ALIPAY_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int HTTP_TIMEOUT_MS = 8000;

    private final BiFunction<String, Map<String, String>, String> formPoster;

    @Autowired
    public AlipayOAuthClient() {
        this((url, params) -> {
            String formBody = params.entrySet().stream()
                    .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                    .collect(Collectors.joining("&"));
            try (var resp = HttpRequest.post(url)
                    .timeout(HTTP_TIMEOUT_MS)
                    .header("Content-Type", "application/x-www-form-urlencoded;charset=utf-8")
                    .body(formBody)
                    .execute()) {
                return resp.body();
            }
        });
    }

    AlipayOAuthClient(BiFunction<String, Map<String, String>, String> formPoster) {
        this.formPoster = formPoster;
    }

    @Override
    public OAuthProvider provider() {
        return OAuthProvider.ALIPAY;
    }

    @Override
    public String buildAuthorizeUrl(OAuthProperties.ProviderConfig config, String state) {
        String base = config.isSandbox() ? SANDBOX_AUTHORIZE_URL : PROD_AUTHORIZE_URL;
        return base
                + "?app_id=" + encode(config.getClientId())
                + "&scope=auth_user"
                + "&redirect_uri=" + encode(config.getRedirectUri())
                + "&state=" + encode(state);
    }

    @Override
    public OAuthUserProfile fetchUserProfile(OAuthProperties.ProviderConfig config, String authCode) {
        String gateway = config.isSandbox() ? SANDBOX_GATEWAY_URL : PROD_GATEWAY_URL;
        Map<String, String> tokenParams = baseParams(config.getClientId(), "alipay.system.oauth.token");
        tokenParams.put("grant_type", "authorization_code");
        tokenParams.put("code", authCode);
        tokenParams.put("sign", signRsa2(tokenParams, config.getClientSecret()));

        JSONObject tokenRoot = parseJsonSafely(formPoster.apply(gateway, tokenParams), "支付宝换取 access_token 失败");
        checkErrorResponse(tokenRoot, "支付宝换取 access_token 失败");
        JSONObject tokenNode = tokenRoot.getJSONObject("alipay_system_oauth_token_response");
        if (tokenNode == null) {
            throw new IllegalStateException("支付宝授权失败：响应缺少 alipay_system_oauth_token_response");
        }
        String accessToken = trimToNull(tokenNode.getStr("access_token"));
        String providerUid = firstNonBlank(tokenNode.getStr("open_id"), tokenNode.getStr("user_id"));
        if (accessToken == null || providerUid == null) {
            throw new IllegalStateException("支付宝授权失败：未返回 access_token 或用户标识");
        }

        String nickname = null;
        String avatarUrl = null;
        try {
            Map<String, String> infoParams = baseParams(config.getClientId(), "alipay.user.info.share");
            infoParams.put("auth_token", accessToken);
            infoParams.put("sign", signRsa2(infoParams, config.getClientSecret()));

            JSONObject infoRoot = parseJsonSafely(formPoster.apply(gateway, infoParams), "拉取支付宝用户资料失败");
            JSONObject infoNode = infoRoot.getJSONObject("alipay_user_info_share_response");
            if (infoNode != null && "10000".equals(infoNode.getStr("code"))) {
                nickname = firstNonBlank(infoNode.getStr("nick_name"), infoNode.getStr("user_name"));
                avatarUrl = trimToNull(infoNode.getStr("avatar"));
            }
        } catch (Exception e) {
            log.warn("[支付宝登录] 拉取昵称头像失败，降级继续登录 uid={}: {}", providerUid, e.getMessage());
        }

        return new OAuthUserProfile(OAuthProvider.ALIPAY, providerUid, null, nickname, avatarUrl);
    }

    private static Map<String, String> baseParams(String appId, String method) {
        Map<String, String> params = new TreeMap<>();
        params.put("app_id", appId == null ? "" : appId.trim());
        params.put("method", method);
        params.put("format", "JSON");
        params.put("charset", "utf-8");
        params.put("sign_type", "RSA2");
        params.put("timestamp", ZonedDateTime.now(CHINA_ZONE).format(ALIPAY_TIME_FMT));
        params.put("version", "1.0");
        return params;
    }

    private static String signRsa2(Map<String, String> sortedParams, String rawPrivateKey) {
        String signContent = sortedParams.entrySet().stream()
                .filter(e -> !"sign".equals(e.getKey()) && e.getValue() != null && !e.getValue().isBlank())
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&"));
        try {
            String normalized = normalizePrivateKey(rawPrivateKey);
            byte[] keyBytes = Base64.getDecoder().decode(normalized);
            PrivateKey privateKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey);
            signature.update(signContent.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (Exception e) {
            throw new IllegalStateException("支付宝 RSA2 应用私钥格式无效或签名失败（请使用 PKCS#8 格式应用私钥）", e);
        }
    }

    private static String normalizePrivateKey(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("未配置支付宝应用私钥");
        }
        return raw
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
    }

    private static void checkErrorResponse(JSONObject root, String prefix) {
        JSONObject err = root.getJSONObject("error_response");
        if (err != null) {
            String detail = firstNonBlank(err.getStr("sub_msg"), err.getStr("msg"), err.getStr("code"));
            throw new IllegalStateException(prefix + ": " + detail);
        }
    }

    private static JSONObject parseJsonSafely(String raw, String fallbackMsg) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(fallbackMsg + "（空响应）");
        }
        try {
            return JSONUtil.parseObj(raw);
        } catch (Exception e) {
            throw new IllegalStateException(fallbackMsg, e);
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            String cleaned = trimToNull(v);
            if (cleaned != null) {
                return cleaned;
            }
        }
        return null;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value.trim(), StandardCharsets.UTF_8);
    }

    private static String trimToNull(String raw) {
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }
}
