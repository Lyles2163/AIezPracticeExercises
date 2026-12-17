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
 * Gitee（码云）OAuth2 协议客户端。
 * 流程：/oauth/authorize 拿 code -> POST /oauth/token（form-urlencoded）换 access_token -> GET /api/v5/user 拉取资料。
 */
@Component
public class GiteeOAuthClient implements OAuthProviderClient {

    private static final String AUTHORIZE_URL = "https://gitee.com/oauth/authorize";
    private static final String TOKEN_URL = "https://gitee.com/oauth/token";
    private static final String USER_URL = "https://gitee.com/api/v5/user";
    private static final String USER_AGENT = "EZ-Up-AuthModule";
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
    public GiteeOAuthClient() {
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

    GiteeOAuthClient(PostExecutor postExecutor, GetExecutor getExecutor) {
        this.postExecutor = postExecutor;
        this.getExecutor = getExecutor;
    }

    @Override
    public OAuthProvider provider() {
        return OAuthProvider.GITEE;
    }

    @Override
    public String buildAuthorizeUrl(OAuthProperties.ProviderConfig config, String state) {
        return AUTHORIZE_URL
                + "?client_id=" + encode(config.getClientId())
                + "&redirect_uri=" + encode(config.getRedirectUri())
                + "&response_type=code"
                + "&scope=" + encode("user_info")
                + "&state=" + encode(state);
    }

    @Override
    public OAuthUserProfile fetchUserProfile(OAuthProperties.ProviderConfig config, String code) {
        String formBody = "grant_type=authorization_code"
                + "&code=" + encode(code)
                + "&client_id=" + encode(config.getClientId())
                + "&redirect_uri=" + encode(config.getRedirectUri())
                + "&client_secret=" + encode(config.getClientSecret());

        Map<String, String> tokenHeaders = new LinkedHashMap<>();
        tokenHeaders.put("Accept", "application/json");
        tokenHeaders.put("Content-Type", "application/x-www-form-urlencoded");
        tokenHeaders.put("User-Agent", USER_AGENT);

        String tokenResp = postExecutor.post(TOKEN_URL, formBody, tokenHeaders);
        JSONObject tokenJson = parseJsonSafely(tokenResp, "Gitee 换取 access_token 响应异常");
        String error = trimToNull(tokenJson.getStr("error"));
        if (error != null) {
            String desc = trimToNull(tokenJson.getStr("error_description"));
            throw new IllegalStateException("Gitee 授权失败: " + error + (desc != null ? " - " + desc : ""));
        }
        String accessToken = trimToNull(tokenJson.getStr("access_token"));
        if (accessToken == null) {
            throw new IllegalStateException("Gitee 授权失败：未返回 access_token");
        }

        Map<String, String> userHeaders = new LinkedHashMap<>();
        userHeaders.put("Accept", "application/json");
        userHeaders.put("User-Agent", USER_AGENT);

        String userResp = getExecutor.get(USER_URL + "?access_token=" + encode(accessToken), userHeaders);
        JSONObject userJson = parseJsonSafely(userResp, "拉取 Gitee 用户资料失败");
        Object idObj = userJson.get("id");
        String providerUid = idObj == null ? null : String.valueOf(idObj).trim();
        if (providerUid == null || providerUid.isBlank()) {
            throw new IllegalStateException("Gitee 授权失败：未获取到用户 ID");
        }
        String name = trimToNull(userJson.getStr("name"));
        String login = trimToNull(userJson.getStr("login"));
        String nickname = name != null ? name : login;
        String avatarUrl = trimToNull(userJson.getStr("avatar_url"));
        return new OAuthUserProfile(OAuthProvider.GITEE, providerUid, null, nickname, avatarUrl);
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
