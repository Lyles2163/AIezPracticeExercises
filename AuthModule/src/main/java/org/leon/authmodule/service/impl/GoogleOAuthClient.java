package org.leon.authmodule.service.impl;

import cn.hutool.http.HttpRequest;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;
import org.leon.authmodule.service.OAuthProviderClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Google OAuth 2.0 / OpenID Connect 客户端。
 * 授权 -> POST oauth2.googleapis.com/token（表单提交）-> GET openidconnect.googleapis.com/v1/userinfo。
 */
@Component
public class GoogleOAuthClient implements OAuthProviderClient {

    private static final String AUTHORIZE_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String USERINFO_URL = "https://openidconnect.googleapis.com/v1/userinfo";
    private static final int HTTP_TIMEOUT_MS = 8000;

    @FunctionalInterface
    interface PostExecutor {
        String post(String url, String body, Map<String, String> headers);
    }

    @FunctionalInterface
    interface GetExecutor {
        String get(String url, Map<String, String> headers);
    }

    private final PostExecutor postExecutor;
    private final GetExecutor getExecutor;

    @Autowired
    public GoogleOAuthClient() {
        this(
                (url, body, headers) -> {
                    HttpRequest req = HttpRequest.post(url).timeout(HTTP_TIMEOUT_MS).body(body);
                    headers.forEach(req::header);
                    try (var resp = req.execute()) {
                        return resp.body();
                    }
                },
                (url, headers) -> {
                    HttpRequest req = HttpRequest.get(url).timeout(HTTP_TIMEOUT_MS);
                    headers.forEach(req::header);
                    try (var resp = req.execute()) {
                        return resp.body();
                    }
                });
    }

    GoogleOAuthClient(PostExecutor postExecutor, GetExecutor getExecutor) {
        this.postExecutor = postExecutor;
        this.getExecutor = getExecutor;
    }

    @Override
    public OAuthProvider provider() {
        return OAuthProvider.GOOGLE;
    }

    @Override
    public String buildAuthorizeUrl(OAuthProperties.ProviderConfig config, String state) {
        return AUTHORIZE_URL
                + "?response_type=code"
                + "&client_id=" + encode(config.getClientId())
                + "&redirect_uri=" + encode(config.getRedirectUri())
                + "&scope=" + encode("openid profile email")
                + "&state=" + encode(state)
                + "&prompt=select_account";
    }

    @Override
    public OAuthUserProfile fetchUserProfile(OAuthProperties.ProviderConfig config, String code) {
        String formBody = "grant_type=authorization_code"
                + "&client_id=" + encode(config.getClientId())
                + "&client_secret=" + encode(config.getClientSecret())
                + "&code=" + encode(code)
                + "&redirect_uri=" + encode(config.getRedirectUri());

        Map<String, String> tokenHeaders = new LinkedHashMap<>();
        tokenHeaders.put("Content-Type", "application/x-www-form-urlencoded");
        tokenHeaders.put("Accept", "application/json");

        String tokenResp = postExecutor.post(TOKEN_URL, formBody, tokenHeaders);
        JSONObject tokenJson = parseJsonSafely(tokenResp, "Google 换取 access_token 响应异常");
        String error = trimToNull(tokenJson.getStr("error"));
        if (error != null) {
            String desc = trimToNull(tokenJson.getStr("error_description"));
            throw new IllegalStateException("Google 授权失败: " + error + (desc != null ? " - " + desc : ""));
        }
        String accessToken = trimToNull(tokenJson.getStr("access_token"));
        if (accessToken == null) {
            throw new IllegalStateException("Google 授权失败：未返回 access_token");
        }

        Map<String, String> userHeaders = new LinkedHashMap<>();
        userHeaders.put("Authorization", "Bearer " + accessToken);
        userHeaders.put("Accept", "application/json");

        String userResp = getExecutor.get(USERINFO_URL, userHeaders);
        JSONObject userJson = parseJsonSafely(userResp, "拉取 Google 用户资料失败");
        String sub = trimToNull(userJson.getStr("sub"));
        if (sub == null) {
            throw new IllegalStateException("Google 授权失败：未获取到用户唯一标识 sub");
        }
        String name = trimToNull(userJson.getStr("name"));
        String email = trimToNull(userJson.getStr("email"));
        String nickname = name != null ? name : email;
        String avatarUrl = trimToNull(userJson.getStr("picture"));
        return new OAuthUserProfile(OAuthProvider.GOOGLE, sub, null, nickname, avatarUrl);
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

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value.trim(), StandardCharsets.UTF_8);
    }

    private static String trimToNull(String raw) {
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }
}
