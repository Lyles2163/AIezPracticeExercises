package org.leon.authmodule.service.impl;

import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;
import org.leon.authmodule.service.OAuthProviderClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * QQ 互联（网站应用）OAuth2 协议客户端。
 * 兼容 QQ 响应的三种格式：标准 JSON、JSONP（callback( {...} );）与 QueryString（access_token=...）。
 */
@Slf4j
@Component
public class QqOAuthClient implements OAuthProviderClient {

    private static final String AUTHORIZE_URL = "https://graph.qq.com/oauth2.0/authorize";
    private static final String TOKEN_URL = "https://graph.qq.com/oauth2.0/token";
    private static final String ME_URL = "https://graph.qq.com/oauth2.0/me";
    private static final String USER_INFO_URL = "https://graph.qq.com/user/get_user_info";
    private static final int HTTP_TIMEOUT_MS = 8000;

    private final Function<String, String> httpGet;

    @Autowired
    public QqOAuthClient() {
        this(url -> HttpUtil.get(url, HTTP_TIMEOUT_MS));
    }

    QqOAuthClient(Function<String, String> httpGet) {
        this.httpGet = httpGet;
    }

    @Override
    public OAuthProvider provider() {
        return OAuthProvider.QQ;
    }

    @Override
    public String buildAuthorizeUrl(OAuthProperties.ProviderConfig config, String state) {
        return AUTHORIZE_URL
                + "?response_type=code"
                + "&client_id=" + encode(config.getClientId())
                + "&redirect_uri=" + encode(config.getRedirectUri())
                + "&state=" + encode(state)
                + "&scope=get_user_info";
    }

    @Override
    public OAuthUserProfile fetchUserProfile(OAuthProperties.ProviderConfig config, String code) {
        String tokenUrl = TOKEN_URL
                + "?grant_type=authorization_code"
                + "&client_id=" + encode(config.getClientId())
                + "&client_secret=" + encode(config.getClientSecret())
                + "&code=" + encode(code)
                + "&redirect_uri=" + encode(config.getRedirectUri())
                + "&fmt=json";
        String tokenResp = httpGet.apply(tokenUrl);
        String accessToken = extractAccessToken(tokenResp);

        String meUrl = ME_URL + "?access_token=" + encode(accessToken) + "&fmt=json";
        JSONObject meJson = parseJsonOrJsonp(httpGet.apply(meUrl), "获取 QQ OpenID 失败");
        checkQqError(meJson, "获取 QQ OpenID 失败");
        String openid = trimToNull(meJson.getStr("openid"));
        if (openid == null) {
            throw new IllegalStateException("QQ 授权失败：未返回 openid");
        }
        String unionid = trimToNull(meJson.getStr("unionid"));

        String nickname = null;
        String avatarUrl = null;
        try {
            String infoUrl = USER_INFO_URL
                    + "?access_token=" + encode(accessToken)
                    + "&oauth_consumer_key=" + encode(config.getClientId())
                    + "&openid=" + encode(openid);
            JSONObject infoJson = parseJsonOrJsonp(httpGet.apply(infoUrl), "获取 QQ 用户资料失败");
            Integer ret = infoJson.getInt("ret");
            if (ret == null || ret == 0) {
                nickname = trimToNull(infoJson.getStr("nickname"));
                String hdAvatar = trimToNull(infoJson.getStr("figureurl_qq_2"));
                avatarUrl = hdAvatar != null ? hdAvatar : trimToNull(infoJson.getStr("figureurl_qq_1"));
            }
        } catch (Exception e) {
            // 已经拿到 openid，资料接口偶发抖动不阻断主登录流程
            log.warn("[QQ 登录] 获取昵称头像失败，降级继续登录 openid={}: {}", openid, e.getMessage());
        }

        return new OAuthUserProfile(OAuthProvider.QQ, openid, unionid, nickname, avatarUrl);
    }

    private String extractAccessToken(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("QQ 换取 access_token 失败（空响应）");
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("callback")) {
            JSONObject json = parseJsonOrJsonp(trimmed, "QQ 换取 access_token 失败");
            checkQqError(json, "QQ 换取 access_token 失败");
            String token = trimToNull(json.getStr("access_token"));
            if (token == null) {
                throw new IllegalStateException("QQ 授权失败：未返回 access_token");
            }
            return token;
        }
        Map<String, String> params = parseQueryString(trimmed);
        String token = trimToNull(params.get("access_token"));
        if (token == null) {
            throw new IllegalStateException("QQ 换取 access_token 失败: " + trimmed);
        }
        return token;
    }

    private static JSONObject parseJsonOrJsonp(String raw, String fallbackMsg) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(fallbackMsg + "（空响应）");
        }
        String trimmed = raw.trim();
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException(fallbackMsg + "：" + trimmed);
        }
        try {
            return JSONUtil.parseObj(trimmed.substring(start, end + 1));
        } catch (Exception e) {
            throw new IllegalStateException(fallbackMsg, e);
        }
    }

    private static void checkQqError(JSONObject json, String prefix) {
        String error = trimToNull(json.getStr("error"));
        if (error != null) {
            String desc = trimToNull(json.getStr("error_description"));
            throw new IllegalStateException(prefix + ": error=" + error + (desc != null ? " " + desc : ""));
        }
    }

    private static Map<String, String> parseQueryString(String query) {
        Map<String, String> map = new HashMap<>();
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value.trim(), StandardCharsets.UTF_8);
    }

    private static String trimToNull(String raw) {
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }
}
