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

class GitHubOAuthClientTest {

    private OAuthProperties.ProviderConfig config() {
        OAuthProperties.ProviderConfig cfg = new OAuthProperties.ProviderConfig();
        cfg.setClientId("gh-client-1");
        cfg.setClientSecret("gh-secret-1");
        cfg.setRedirectUri("http://localhost:5173/oauth/callback/github");
        return cfg;
    }

    @Test
    @DisplayName("构造 GitHub 授权链接：携带 client_id、编码后的 redirect_uri、scope 和 state")
    void buildAuthorizeUrlShouldContainRequiredParams() {
        GitHubOAuthClient client = new GitHubOAuthClient((u, b, h) -> "{}", (u, h) -> "{}");

        String url = client.buildAuthorizeUrl(config(), "state-xyz");

        assertTrue(url.startsWith("https://github.com/login/oauth/authorize?"));
        assertTrue(url.contains("client_id=gh-client-1"));
        assertTrue(url.contains("redirect_uri=http%3A%2F%2Flocalhost%3A5173%2Foauth%2Fcallback%2Fgithub"));
        assertTrue(url.contains("scope=read%3Auser"));
        assertTrue(url.contains("state=state-xyz"));
    }

    @Test
    @DisplayName("换取 GitHub token 并拉取用户信息：校验请求头 Accept / Authorization / User-Agent")
    void fetchUserProfileShouldExchangeTokenAndParseUser() {
        List<Map<String, String>> postHeaders = new ArrayList<>();
        List<Map<String, String>> getHeaders = new ArrayList<>();

        GitHubOAuthClient client = new GitHubOAuthClient(
                (url, body, headers) -> {
                    postHeaders.add(headers);
                    assertEquals("https://github.com/login/oauth/access_token", url);
                    assertTrue(body.contains("\"code\":\"code-123\""));
                    return "{\"access_token\":\"gho_token_abc\",\"token_type\":\"bearer\"}";
                },
                (url, headers) -> {
                    getHeaders.add(headers);
                    assertEquals("https://api.github.com/user", url);
                    return "{\"id\":9527,\"login\":\"octocat\",\"name\":\"Octo Cat\",\"avatar_url\":\"https://avatars.example/9527.png\"}";
                });

        OAuthUserProfile profile = client.fetchUserProfile(config(), "code-123");

        assertEquals(OAuthProvider.GITHUB, profile.provider());
        assertEquals("9527", profile.providerUid());
        assertEquals("Octo Cat", profile.nickname());
        assertEquals("https://avatars.example/9527.png", profile.avatarUrl());
        assertEquals("application/json", postHeaders.get(0).get("Accept"));
        assertEquals("Bearer gho_token_abc", getHeaders.get(0).get("Authorization"));
        assertTrue(getHeaders.get(0).get("User-Agent") != null && !getHeaders.get(0).get("User-Agent").isBlank());
    }

    @Test
    @DisplayName("GitHub 换 token 返回 error 时抛出明确业务异常")
    void fetchUserProfileShouldFailOnTokenError() {
        GitHubOAuthClient client = new GitHubOAuthClient(
                (url, body, headers) -> "{\"error\":\"bad_verification_code\",\"error_description\":\"The code passed is incorrect or expired.\"}",
                (url, headers) -> {
                    throw new AssertionError("不应调用 /user");
                });

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client.fetchUserProfile(config(), "expired-code"));
        assertTrue(ex.getMessage().contains("bad_verification_code"));
    }
}
