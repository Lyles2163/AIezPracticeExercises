package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GiteeOAuthClientTest {

    private OAuthProperties.ProviderConfig config() {
        OAuthProperties.ProviderConfig c = new OAuthProperties.ProviderConfig();
        c.setClientId("gitee-client-1");
        c.setClientSecret("gitee-secret-1");
        c.setRedirectUri("https://ezupwork.l2.ink/oauth/callback/gitee");
        return c;
    }

    @Test
    @DisplayName("构造 Gitee OAuth2 授权页链接：携带 client_id、redirect_uri、response_type=code、scope 与 state")
    void buildAuthorizeUrlShouldContainRequiredParams() {
        GiteeOAuthClient client = new GiteeOAuthClient((u, b, h) -> "", (u, h) -> "");

        String url = client.buildAuthorizeUrl(config(), "st_gt_1");

        assertTrue(url.startsWith("https://gitee.com/oauth/authorize?"));
        assertTrue(url.contains("client_id=gitee-client-1"));
        assertTrue(url.contains("response_type=code"));
        assertTrue(url.contains("scope=user_info"));
        assertTrue(url.contains("state=st_gt_1"));
        assertTrue(url.contains("redirect_uri=https%3A%2F%2Fezupwork.l2.ink%2Foauth%2Fcallback%2Fgitee"));
    }

    @Test
    @DisplayName("授权码换取 access_token 并拉取 Gitee 用户资料，优先取 name、缺失时回退 login")
    void fetchUserProfileShouldExchangeTokenAndParseProfile() {
        AtomicReference<String> capturedPostBody = new AtomicReference<>();
        AtomicReference<String> capturedGetUrl = new AtomicReference<>();

        GiteeOAuthClient client = new GiteeOAuthClient(
                (url, body, headers) -> {
                    capturedPostBody.set(body);
                    return "{\"access_token\":\"gt_tok_9\",\"token_type\":\"bearer\"}";
                },
                (url, headers) -> {
                    capturedGetUrl.set(url);
                    return "{\"id\":9527123,\"login\":\"lyles_gitee\",\"name\":\"码云小羊\",\"avatar_url\":\"https://portrait.gitee.com/u/1.png\"}";
                });

        OAuthUserProfile profile = client.fetchUserProfile(config(), "gt-code-1");

        assertEquals(OAuthProvider.GITEE, profile.provider());
        assertEquals("9527123", profile.providerUid());
        assertEquals("码云小羊", profile.nickname());
        assertEquals("https://portrait.gitee.com/u/1.png", profile.avatarUrl());
        assertTrue(capturedPostBody.get().contains("grant_type=authorization_code"));
        assertTrue(capturedPostBody.get().contains("code=gt-code-1"));
        assertTrue(capturedPostBody.get().contains("client_id=gitee-client-1"));
        assertTrue(capturedPostBody.get().contains("client_secret=gitee-secret-1"));
        assertTrue(capturedGetUrl.get().contains("https://gitee.com/api/v5/user"));
        assertTrue(capturedGetUrl.get().contains("access_token=gt_tok_9"));
    }

    @Test
    @DisplayName("Gitee 返回 error 时抛出明确中文异常")
    void fetchUserProfileShouldFailOnGiteeErrorResponse() {
        GiteeOAuthClient client = new GiteeOAuthClient(
                (url, body, headers) -> "{\"error\":\"invalid_grant\",\"error_description\":\"The provided authorization grant is invalid\"}",
                (url, headers) -> "{}");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client.fetchUserProfile(config(), "bad-code"));
        assertTrue(ex.getMessage().contains("invalid_grant"));
    }
}
