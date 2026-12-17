package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.leon.authmodule.config.AuthCacheKeys;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.config.UserOAuthSchemaInitializer;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.mapper.UserOAuthMapper;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;
import org.leon.authmodule.pojo.UserOAuth;
import org.leon.authmodule.pojo.Users;
import org.leon.authmodule.service.AuthService;
import org.leon.authmodule.service.OAuthProviderClient;
import org.leon.authmodule.service.RegisteredUserCountService;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OAuthLoginServiceTest {

    private static final String CLIENT_IP = "203.0.113.8";

    @Mock private OAuthProviderClient githubClient;
    @Mock private OAuthProviderClient qqClient;
    @Mock private OAuthProviderClient googleClient;
    @Mock private OAuthProviderClient alipayClient;
    @Mock private OAuthProviderClient giteeClient;
    @Mock private StringRedisTemplate stringRedisTemplate;
    @Mock private ValueOperations<String, String> valueOps;
    @Mock private AuthMapper authMapper;
    @Mock private UserOAuthMapper userOAuthMapper;
    @Mock private AuthService authService;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private RegisteredUserCountService registeredUserCountService;

    private OAuthProperties properties;
    private OAuthLoginServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(githubClient.provider()).thenReturn(OAuthProvider.GITHUB);
        lenient().when(qqClient.provider()).thenReturn(OAuthProvider.QQ);
        lenient().when(googleClient.provider()).thenReturn(OAuthProvider.GOOGLE);
        lenient().when(alipayClient.provider()).thenReturn(OAuthProvider.ALIPAY);
        lenient().when(giteeClient.provider()).thenReturn(OAuthProvider.GITEE);

        properties = new OAuthProperties();
        properties.setStateTtlSeconds(300);
        properties.getGithub().setClientId("gh-id");
        properties.getGithub().setClientSecret("gh-sec");
        properties.getGithub().setRedirectUri("http://localhost:5173/oauth/callback/github");
        properties.getQq().setClientId("qq-id");
        properties.getQq().setClientSecret("qq-sec");
        properties.getQq().setRedirectUri("http://localhost:5173/oauth/callback/qq");
        properties.getGoogle().setClientId("gg-id");
        properties.getGoogle().setClientSecret("gg-sec");
        properties.getGoogle().setRedirectUri("http://localhost:5173/oauth/callback/google");
        properties.getAlipay().setClientId("ali-id");
        properties.getAlipay().setClientSecret("ali-private-key");
        properties.getAlipay().setRedirectUri("http://localhost:5173/oauth/callback/alipay");
        properties.getGitee().setClientId("gt-id");
        properties.getGitee().setClientSecret("gt-sec");
        properties.getGitee().setRedirectUri("http://localhost:5173/oauth/callback/gitee");

        service = new OAuthLoginServiceImpl(
                properties,
                List.of(githubClient, qqClient, googleClient, alipayClient, giteeClient),
                stringRedisTemplate,
                authMapper,
                userOAuthMapper,
                authService,
                passwordEncoder,
                registeredUserCountService);
    }

    @Test
    @DisplayName("真实模式获取 GitHub 授权地址：写 Redis state 并调用 GitHub 客户端构造 URL")
    void createAuthorizeUrlShouldStoreStateAndDelegateToClient() {
        when(githubClient.buildAuthorizeUrl(eq(properties.getGithub()), anyString()))
                .thenAnswer(inv -> "https://github.com/login/oauth/authorize?state=" + inv.getArgument(1));

        Map<String, Object> data = service.createAuthorizeUrl("github");

        assertEquals("github", data.get("provider"));
        assertEquals(Boolean.FALSE, data.get("mock"));
        String url = (String) data.get("authorizeUrl");
        assertTrue(url.startsWith("https://github.com/login/oauth/authorize?state="));
        verify(valueOps).set(anyString(), eq("http://localhost:5173/oauth/callback/github"), eq(Duration.ofSeconds(300)));
    }

    @Test
    @DisplayName("本地 mock 模式：无需配置密钥，直接返回前端模拟回调路径并写 state")
    void createAuthorizeUrlInMockModeShouldReturnLocalCallbackPath() {
        properties.setMock(true);
        properties.getQq().setClientId("");
        properties.getQq().setClientSecret("");

        Map<String, Object> data = service.createAuthorizeUrl("qq");

        assertEquals("qq", data.get("provider"));
        assertEquals(Boolean.TRUE, data.get("mock"));
        String url = (String) data.get("authorizeUrl");
        assertTrue(url.startsWith("/oauth/callback/qq?code=mock_qq_code&state="));
        verify(qqClient, never()).buildAuthorizeUrl(any(), anyString());
    }

    @Test
    @DisplayName("未配置密钥且未开 mock 时明确报错提示环境变量名")
    void createAuthorizeUrlWithoutConfigShouldFailClearly() {
        properties.getGithub().setClientId("");
        properties.getGithub().setClientSecret("");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.createAuthorizeUrl("github"));
        assertTrue(ex.getMessage().contains("OAUTH_GITHUB_CLIENT_ID"));
    }

    @Test
    @DisplayName("回调：state 无效或已被消费时拒绝登录")
    void handleCallbackShouldRejectInvalidState() {
        when(valueOps.getAndDelete(AuthCacheKeys.oauthStateKey("github", "bad-state"))).thenReturn(null);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.handleCallback("github", "code-1", "bad-state", CLIENT_IP));
        assertTrue(ex.getMessage().contains("失效"));
        verifyNoInteractions(authMapper, userOAuthMapper, authService);
    }

    @Test
    @DisplayName("回调：GitHub 首次登录自动建 gh_ 账号并绑定 user_oauth，签发 JWT")
    void handleCallbackShouldAutoCreateUserOnFirstGitHubLogin() {
        when(valueOps.getAndDelete(AuthCacheKeys.oauthStateKey("github", "st-1"))).thenReturn("1");
        when(githubClient.fetchUserProfile(properties.getGithub(), "code-ok"))
                .thenReturn(new OAuthUserProfile(OAuthProvider.GITHUB, "9527", null, "Octo", "https://a/1.png"));
        when(userOAuthMapper.selectByProviderAndUid("github", "9527")).thenReturn(null);
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$hash");
        doAnswer(inv -> {
            Users u = inv.getArgument(0);
            u.setId(88L);
            return 1;
        }).when(authMapper).insertOAuthUser(any(Users.class));

        Users saved = new Users();
        saved.setId(88L);
        saved.setUsername("gh_abc1234567");
        when(authMapper.selectByUserId(88L)).thenReturn(saved);
        Map<String, Object> jwtMap = new HashMap<>();
        jwtMap.put("token", "jwt-gh");
        jwtMap.put("userName", "gh_abc1234567");
        when(authService.issueLogin(saved, CLIENT_IP)).thenReturn(jwtMap);

        Map<String, Object> result = service.handleCallback("github", "code-ok", "st-1", CLIENT_IP);

        assertEquals("jwt-gh", result.get("token"));
        assertEquals("github", result.get("provider"));
        ArgumentCaptor<Users> userCap = ArgumentCaptor.forClass(Users.class);
        verify(authMapper).insertOAuthUser(userCap.capture());
        assertTrue(userCap.getValue().getUsername().startsWith("gh_"));

        ArgumentCaptor<UserOAuth> bindCap = ArgumentCaptor.forClass(UserOAuth.class);
        verify(userOAuthMapper).insert(bindCap.capture());
        assertEquals(88L, bindCap.getValue().getUserId());
        assertEquals("github", bindCap.getValue().getProvider());
        assertEquals("9527", bindCap.getValue().getProviderUid());
        verify(registeredUserCountService).evictCache();
    }

    @Test
    @DisplayName("回调：QQ 已绑定用户直接复用原账号，不重复建号")
    void handleCallbackShouldReuseExistingQqBinding() {
        when(valueOps.getAndDelete(AuthCacheKeys.oauthStateKey("qq", "st-2"))).thenReturn("1");
        when(qqClient.fetchUserProfile(properties.getQq(), "qq-code"))
                .thenReturn(new OAuthUserProfile(OAuthProvider.QQ, "OPENID_1", null, "企鹅", "https://q/1.png"));
        UserOAuth binding = new UserOAuth();
        binding.setUserId(42L);
        binding.setProvider("qq");
        binding.setProviderUid("OPENID_1");
        when(userOAuthMapper.selectByProviderAndUid("qq", "OPENID_1")).thenReturn(binding);

        Users existing = new Users();
        existing.setId(42L);
        existing.setUsername("qq_olduser001");
        when(authMapper.selectByUserId(42L)).thenReturn(existing);
        Map<String, Object> jwtMap = new HashMap<>();
        jwtMap.put("token", "jwt-qq");
        jwtMap.put("userName", "qq_olduser001");
        when(authService.issueLogin(existing, CLIENT_IP)).thenReturn(jwtMap);

        Map<String, Object> result = service.handleCallback("qq", "qq-code", "st-2", CLIENT_IP);

        assertEquals("jwt-qq", result.get("token"));
        verify(authMapper, never()).insertOAuthUser(any());
        verify(userOAuthMapper, never()).insert(any(UserOAuth.class));
    }

    @Test
    @DisplayName("多回调白名单：支持按前端传入的允许 redirectUri 授权，并在回调换票时透传同一 redirectUri")
    void createAuthorizeUrlAndCallbackShouldSupportAllowlistedRedirectUri() {
        properties.getGithub().setRedirectUri(
                "http://103.236.98.145:9878/oauth/callback/github, http://localhost:5173/oauth/callback/github");
        String requested = "http://localhost:5173/oauth/callback/github";
        ArgumentCaptor<OAuthProperties.ProviderConfig> cfgCap =
                ArgumentCaptor.forClass(OAuthProperties.ProviderConfig.class);
        when(githubClient.buildAuthorizeUrl(cfgCap.capture(), anyString()))
                .thenReturn("https://github.com/login/oauth/authorize?ok=1");

        service.createAuthorizeUrl("github", requested);

        assertEquals(requested, cfgCap.getValue().getRedirectUri());
        verify(valueOps).set(anyString(), eq(requested), eq(Duration.ofSeconds(300)));

        when(valueOps.getAndDelete(AuthCacheKeys.oauthStateKey("github", "st-multi"))).thenReturn(requested);
        ArgumentCaptor<OAuthProperties.ProviderConfig> cbCfgCap =
                ArgumentCaptor.forClass(OAuthProperties.ProviderConfig.class);
        when(githubClient.fetchUserProfile(cbCfgCap.capture(), eq("code-m")))
                .thenReturn(new OAuthUserProfile(OAuthProvider.GITHUB, "9528", null, "Octo2", null));
        UserOAuth binding = new UserOAuth();
        binding.setUserId(42L);
        when(userOAuthMapper.selectByProviderAndUid("github", "9528")).thenReturn(binding);
        Users existing = new Users();
        existing.setId(42L);
        existing.setUsername("gh_exist");
        when(authMapper.selectByUserId(42L)).thenReturn(existing);
        when(authService.issueLogin(existing, CLIENT_IP)).thenReturn(new HashMap<>(Map.of("token", "t-m")));

        Map<String, Object> res = service.handleCallback("github", "code-m", "st-multi", CLIENT_IP);

        assertEquals("t-m", res.get("token"));
        assertEquals(requested, cbCfgCap.getValue().getRedirectUri());
    }

    @Test
    @DisplayName("多回调白名单：拒绝未在白名单内的 redirectUri，防开放重定向")
    void createAuthorizeUrlShouldRejectDisallowedRedirectUri() {
        properties.getGithub().setRedirectUri("http://103.236.98.145:9878/oauth/callback/github");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.createAuthorizeUrl("github", "https://evil.example/oauth/callback/github"));
        assertTrue(ex.getMessage().contains("回调地址"));
        verify(githubClient, never()).buildAuthorizeUrl(any(), anyString());
    }

    @Test
    @DisplayName("按平台独立 mock：仅给 Google 开启 mock 时不影响 GitHub 走真实授权")
    void perProviderMockShouldOnlyMockEnabledProvider() {
        properties.setMock(false);
        properties.getGoogle().setMock(true);
        properties.getGoogle().setClientId("");
        properties.getGoogle().setClientSecret("");
        when(githubClient.buildAuthorizeUrl(eq(properties.getGithub()), anyString()))
                .thenReturn("https://github.com/login/oauth/authorize?real=1");

        Map<String, Object> ggData = service.createAuthorizeUrl("google");
        Map<String, Object> ghData = service.createAuthorizeUrl("github");

        assertEquals(Boolean.TRUE, ggData.get("mock"));
        assertTrue(((String) ggData.get("authorizeUrl")).startsWith("/oauth/callback/google?code=mock_google_code&state="));
        assertEquals(Boolean.FALSE, ghData.get("mock"));
        assertEquals("https://github.com/login/oauth/authorize?real=1", ghData.get("authorizeUrl"));
    }

    @Test
    @DisplayName("回调：支付宝首次登录自动创建 ali_ 账号并绑定 user_oauth")
    void handleCallbackShouldAutoCreateAlipayUserOnFirstLogin() {
        when(valueOps.getAndDelete(AuthCacheKeys.oauthStateKey("alipay", "st-ali"))).thenReturn("http://localhost:5173/oauth/callback/alipay");
        when(alipayClient.fetchUserProfile(eq(properties.getAlipay()), eq("ali-code")))
                .thenReturn(new OAuthUserProfile(OAuthProvider.ALIPAY, "ali_open_9", null, "支付宝用户", "https://a/ali.png"));
        when(userOAuthMapper.selectByProviderAndUid("alipay", "ali_open_9")).thenReturn(null);
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$hash");
        doAnswer(inv -> {
            Users u = inv.getArgument(0);
            u.setId(91L);
            return 1;
        }).when(authMapper).insertOAuthUser(any(Users.class));
        Users saved = new Users();
        saved.setId(91L);
        saved.setUsername("ali_1234567890");
        when(authMapper.selectByUserId(91L)).thenReturn(saved);
        when(authService.issueLogin(saved, CLIENT_IP)).thenReturn(new HashMap<>(Map.of("token", "jwt-ali")));

        Map<String, Object> res = service.handleCallback("alipay", "ali-code", "st-ali", CLIENT_IP);

        assertEquals("jwt-ali", res.get("token"));
        assertEquals("alipay", res.get("provider"));
        ArgumentCaptor<Users> userCap = ArgumentCaptor.forClass(Users.class);
        verify(authMapper).insertOAuthUser(userCap.capture());
        assertTrue(userCap.getValue().getUsername().startsWith("ali_"));
    }

    @Test
    @DisplayName("回调：Gitee 首次登录自动创建 gt_ 账号并绑定 user_oauth")
    void handleCallbackShouldAutoCreateGiteeUserOnFirstLogin() {
        when(valueOps.getAndDelete(AuthCacheKeys.oauthStateKey("gitee", "st-gt"))).thenReturn("http://localhost:5173/oauth/callback/gitee");
        when(giteeClient.fetchUserProfile(eq(properties.getGitee()), eq("gt-code")))
                .thenReturn(new OAuthUserProfile(OAuthProvider.GITEE, "gt_uid_7", null, "码云用户", "https://a/gt.png"));
        when(userOAuthMapper.selectByProviderAndUid("gitee", "gt_uid_7")).thenReturn(null);
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$hash");
        doAnswer(inv -> {
            Users u = inv.getArgument(0);
            u.setId(92L);
            return 1;
        }).when(authMapper).insertOAuthUser(any(Users.class));
        Users saved = new Users();
        saved.setId(92L);
        saved.setUsername("gt_1234567890");
        when(authMapper.selectByUserId(92L)).thenReturn(saved);
        when(authService.issueLogin(saved, CLIENT_IP)).thenReturn(new HashMap<>(Map.of("token", "jwt-gt")));

        Map<String, Object> res = service.handleCallback("gitee", "gt-code", "st-gt", CLIENT_IP);

        assertEquals("jwt-gt", res.get("token"));
        assertEquals("gitee", res.get("provider"));
        ArgumentCaptor<Users> userCap = ArgumentCaptor.forClass(Users.class);
        verify(authMapper).insertOAuthUser(userCap.capture());
        assertTrue(userCap.getValue().getUsername().startsWith("gt_"));
    }

    @Test
    @DisplayName("启动自动建表：user_oauth 不存在时创建，已存在时跳过")
    void schemaInitializerShouldCreateTableWhenMissing() {
        when(userOAuthMapper.countUserOAuthTable()).thenReturn(0);
        new UserOAuthSchemaInitializer(userOAuthMapper).run(new DefaultApplicationArguments());
        verify(userOAuthMapper).createUserOAuthTableIfNotExists();
    }
}
