package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoogleOAuthClientTest {

    private OAuthProperties.ProviderConfig config() {
        OAuthProperties.ProviderConfig cfg = new OAuthProperties.ProviderConfig();
        cfg.setClientId("google-client-id.apps.googleusercontent.com");
        cfg.setClientSecret("google-client-secret");
        cfg.setRedirectUri("http://localhost:5173/oauth/callback/google");
        return cfg;
    }

    @Test
    @DisplayName("构造 Google 授权链接：包含 client_id、redirect_uri、openid profile email 与 state")
    void buildAuthorizeUrlShouldContainRequiredParams() {
        GoogleOAuthClient client = new GoogleOAuthClient((u, b, h) -> "{}", (u, h) -> "{}");

        String url = client.buildAuthorizeUrl(config(), "st-gg");

        assertTrue(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"));
        assertTrue(url.contains("response_type=code"));
        assertTrue(url.contains("client_id=google-client-id.apps.googleusercontent.com"));
        assertTrue(url.contains("redirect_uri=http%3A%2F%2Flocalhost%3A5173%2Foauth%2Fcallback%2Fgoogle"));
        assertTrue(url.contains("state=st-gg"));
        assertTrue(url.contains("scope=openid"));
    }

    @Test
    @DisplayName("换取 Google token 并拉取 OIDC userinfo：解析 sub、name 与 picture")
    void fetchUserProfileShouldExchangeTokenAndParseUserInfo() {
        List<String> postBodies = new ArrayList<>();
        List<Map<String, String>> getHeaders = new ArrayList<>();

        GoogleOAuthClient client = new GoogleOAuthClient(
                (url, body, headers) -> {
                    assertEquals("https://oauth2.googleapis.com/token", url);
                    postBodies.add(body);
                    return "{\"access_token\":\"ya29.google_tok\",\"token_type\":\"Bearer\"}";
                },
                (url, headers) -> {
                    assertEquals("https://openidconnect.googleapis.com/v1/userinfo", url);
                    getHeaders.add(headers);
                    return "{\"sub\":\"110169484474386276334\",\"name\":\"Alice Google\",\"picture\":\"https://lh3.example/a.png\"}";
                });

        OAuthUserProfile profile = client.fetchUserProfile(config(), "gg-code-1");

        assertEquals(OAuthProvider.GOOGLE, profile.provider());
        assertEquals("110169484474386276334", profile.providerUid());
        assertEquals("Alice Google", profile.nickname());
        assertEquals("https://lh3.example/a.png", profile.avatarUrl());
        assertTrue(postBodies.get(0).contains("grant_type=authorization_code"));
        assertTrue(postBodies.get(0).contains("code=gg-code-1"));
        assertEquals("Bearer ya29.google_tok", getHeaders.get(0).get("Authorization"));
    }

    @Test
    @DisplayName("Google 换 token 返回 error 时抛出明确业务异常")
    void fetchUserProfileShouldFailOnTokenError() {
        GoogleOAuthClient client = new GoogleOAuthClient(
                (url, body, headers) -> "{\"error\":\"invalid_grant\",\"error_description\":\"Malformed auth code.\"}",
                (url, headers) -> {
                    throw new AssertionError("不应调用 userinfo");
                });

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client.fetchUserProfile(config(), "bad-code"));
        assertTrue(ex.getMessage().contains("invalid_grant"));
    }
}
