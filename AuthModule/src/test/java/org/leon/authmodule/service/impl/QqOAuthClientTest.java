package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QqOAuthClientTest {

    private OAuthProperties.ProviderConfig config() {
        OAuthProperties.ProviderConfig cfg = new OAuthProperties.ProviderConfig();
        cfg.setClientId("102030405");
        cfg.setClientSecret("qq-app-key");
        cfg.setRedirectUri("https://ezupwork.cn/oauth/callback/qq");
        return cfg;
    }

    @Test
    @DisplayName("构造 QQ 互联授权链接：包含 response_type=code、client_id、redirect_uri、state 与 scope")
    void buildAuthorizeUrlShouldContainRequiredParams() {
        QqOAuthClient client = new QqOAuthClient(url -> "{}");

        String url = client.buildAuthorizeUrl(config(), "st-qq");

        assertTrue(url.startsWith("https://graph.qq.com/oauth2.0/authorize?"));
        assertTrue(url.contains("response_type=code"));
        assertTrue(url.contains("client_id=102030405"));
        assertTrue(url.contains("redirect_uri=https%3A%2F%2Fezupwork.cn%2Foauth%2Fcallback%2Fqq"));
        assertTrue(url.contains("scope=get_user_info"));
        assertTrue(url.contains("state=st-qq"));
    }

    @Test
    @DisplayName("兼容 QQ QueryString token 与 JSONP callback(...) openid 响应，并拉取高清头像与昵称")
    void fetchUserProfileShouldHandleQueryTokenAndJsonpOpenId() {
        QqOAuthClient client = new QqOAuthClient(url -> {
            if (url.startsWith("https://graph.qq.com/oauth2.0/token")) {
                return "access_token=QQ_TOK_888&expires_in=7776000&refresh_token=REF";
            }
            if (url.startsWith("https://graph.qq.com/oauth2.0/me")) {
                return "callback( {\"client_id\":\"102030405\",\"openid\":\"OPENID_QQ_99\"} );";
            }
            if (url.startsWith("https://graph.qq.com/user/get_user_info")) {
                return "{\"ret\":0,\"nickname\":\"企鹅同学\",\"figureurl_qq_1\":\"http://q/40.png\",\"figureurl_qq_2\":\"http://q/100.png\"}";
            }
            throw new AssertionError("未知 URL: " + url);
        });

        OAuthUserProfile profile = client.fetchUserProfile(config(), "qq-code");

        assertEquals(OAuthProvider.QQ, profile.provider());
        assertEquals("OPENID_QQ_99", profile.providerUid());
        assertEquals("企鹅同学", profile.nickname());
        assertEquals("http://q/100.png", profile.avatarUrl());
    }

    @Test
    @DisplayName("get_user_info 异常时降级放行，只要拿到 openid 即可完成登录")
    void fetchUserProfileShouldDegradeGracefullyWhenUserInfoFails() {
        QqOAuthClient client = new QqOAuthClient(url -> {
            if (url.startsWith("https://graph.qq.com/oauth2.0/token")) {
                return "{\"access_token\":\"QQ_TOK_777\"}";
            }
            if (url.startsWith("https://graph.qq.com/oauth2.0/me")) {
                return "{\"client_id\":\"102030405\",\"openid\":\"OPENID_ONLY\"}";
            }
            throw new RuntimeException("qq user info timeout");
        });

        OAuthUserProfile profile = client.fetchUserProfile(config(), "qq-code");

        assertEquals("OPENID_ONLY", profile.providerUid());
        assertNull(profile.nickname());
        assertNull(profile.avatarUrl());
    }
}
