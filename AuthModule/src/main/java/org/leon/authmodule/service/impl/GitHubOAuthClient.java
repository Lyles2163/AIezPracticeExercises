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
 * GitHub OAuth App 协议客户端。
 * 关键约束：换 token 必须带 Accept: application/json；调 api.github.com 必须带 User-Agent。
 */
@Component
public class GitHubOAuthClient implements OAuthProviderClient {

    private static final String AUTHORIZE_URL = "https://github.com/login/oauth/authorize";
    private static final String TOKEN_URL = "https://github.com/login/oauth/access_token";
    private static final String USER_URL = "https://api.github.com/user";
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
    public GitHubOAuthClient() {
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

    GitHubOAuthClient(PostExecutor postExecutor, GetExecutor getExecutor) {
        this.postExecutor = postExecutor;
        this.getExecutor = getExecutor;
    }

    @Override
    public OAuthProvider provider() {
        return OAuthProvider.GITHUB;
    }

    @Override
    public String buildAuthorizeUrl(OAuthProperties.ProviderConfig config, String state) {
        return AUTHORIZE_URL
                + "?client_id=" + encode(config.getClientId())
                + "&redirect_uri=" + encode(config.getRedirectUri())
                + "&scope=" + encode("read:user")
                + "&state=" + encode(state);
    }

    @Override
    public OAuthUserProfile fetchUserProfile(OAuthProperties.ProviderConfig config, String code) {
        JSONObject tokenReq = new JSONObject();
        tokenReq.set("client_id", config.getClientId());
        tokenReq.set("client_secret", config.getClientSecret());
        tokenReq.set("code", code);
        tokenReq.set("redirect_uri", config.getRedirectUri());

        Map<String, String> tokenHeaders = new LinkedHashMap<>();
        tokenHeaders.put("Accept", "application/json");
        tokenHeaders.put("Content-Type", "application/json");
        tokenHeaders.put("User-Agent", USER_AGENT);

        String tokenResp = postExecutor.post(TOKEN_URL, tokenReq.toString(), tokenHeaders);
        JSONObject tokenJson = parseJsonSafely(tokenResp, "GitHub 换取 access_token 响应异常");
        String error = tokenJson.getStr("error");
        if (error != null && !error.isBlank()) {
            throw new IllegalStateException("GitHub 授权失败: " + error
                    + (tokenJson.getStr("error_description") != null ? " - " + tokenJson.getStr("error_description") : ""));
        }
        String accessToken = tokenJson.getStr("access_token");
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalStateException("GitHub 授权失败：未返回 access_token");
        }

        Map<String, String> userHeaders = new LinkedHashMap<>();
        userHeaders.put("Authorization", "Bearer " + accessToken);
        userHeaders.put("Accept", "application/vnd.github+json");
        userHeaders.put("User-Agent", USER_AGENT);

        String userResp = getExecutor.get(USER_URL, userHeaders);
        JSONObject userJson = parseJsonSafely(userResp, "拉取 GitHub 用户资料失败");
        Object idObj = userJson.get("id");
        String providerUid = idObj == null ? null : String.valueOf(idObj).trim();
        if (providerUid == null || providerUid.isBlank()) {
            throw new IllegalStateException("GitHub 授权失败：未获取到用户 ID");
        }
        String name = trimToNull(userJson.getStr("name"));
        String login = trimToNull(userJson.getStr("login"));
        String nickname = name != null ? name : login;
        String avatarUrl = trimToNull(userJson.getStr("avatar_url"));
        return new OAuthUserProfile(OAuthProvider.GITHUB, providerUid, null, nickname, avatarUrl);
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
