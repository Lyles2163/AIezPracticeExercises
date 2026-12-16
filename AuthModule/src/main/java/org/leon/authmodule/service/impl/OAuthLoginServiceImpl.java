package org.leon.authmodule.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.config.AuthCacheKeys;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.mapper.UserOAuthMapper;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;
import org.leon.authmodule.pojo.UserOAuth;
import org.leon.authmodule.pojo.Users;
import org.leon.authmodule.service.AuthService;
import org.leon.authmodule.service.OAuthLoginService;
import org.leon.authmodule.service.OAuthProviderClient;
import org.leon.authmodule.service.RegisteredUserCountService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 统一第三方 OAuth2 登录主流程：
 * 1. 生成一次性防 CSRF state 写入 Redis，返回 GitHub / QQ 授权页地址（或本地 mock 回调路径）；
 * 2. 回调时用 GETDEL 原子消费 state，用 code 换取第三方身份；
 * 3. 查找或自动建号绑定 user_oauth，复用 AuthService.issueLogin 签发 JWT。
 */
@Slf4j
@Service
public class OAuthLoginServiceImpl implements OAuthLoginService {

    private final OAuthProperties properties;
    private final Map<OAuthProvider, OAuthProviderClient> clients;
    private final StringRedisTemplate stringRedisTemplate;
    private final AuthMapper authMapper;
    private final UserOAuthMapper userOAuthMapper;
    private final AuthService authService;
    private final PasswordEncoder passwordEncoder;
    private final RegisteredUserCountService registeredUserCountService;

    public OAuthLoginServiceImpl(OAuthProperties properties,
                                 List<OAuthProviderClient> providerClients,
                                 StringRedisTemplate stringRedisTemplate,
                                 AuthMapper authMapper,
                                 UserOAuthMapper userOAuthMapper,
                                 AuthService authService,
                                 PasswordEncoder passwordEncoder,
                                 RegisteredUserCountService registeredUserCountService) {
        this.properties = properties;
        this.clients = new EnumMap<>(OAuthProvider.class);
        for (OAuthProviderClient client : providerClients) {
            this.clients.put(client.provider(), client);
        }
        this.stringRedisTemplate = stringRedisTemplate;
        this.authMapper = authMapper;
        this.userOAuthMapper = userOAuthMapper;
        this.authService = authService;
        this.passwordEncoder = passwordEncoder;
        this.registeredUserCountService = registeredUserCountService;
    }

    @Override
    public Map<String, Object> createAuthorizeUrl(String providerCode, String requestedRedirectUri) {
        OAuthProvider provider = OAuthProvider.fromCode(providerCode);
        OAuthProperties.ProviderConfig config = properties.configOf(provider);
        boolean mock = properties.isMockEnabled(provider);
        if (!mock && !config.isConfigured()) {
            throw new IllegalStateException(provider.getDisplayName() + " 登录未配置：请设置 "
                    + provider.getEnvHint() + "，本地联调可设 OAUTH_MOCK=true");
        }

        int ttlSeconds = Math.max(properties.getStateTtlSeconds(), 60);
        String state = UUID.randomUUID().toString().replace("-", "");

        String stateValue = "1";
        String authorizeUrl;
        if (mock) {
            authorizeUrl = "/oauth/callback/" + provider.getCode()
                    + "?code=mock_" + provider.getCode() + "_code&state=" + state;
        } else {
            String resolvedRedirectUri = config.resolveRedirectUri(requestedRedirectUri);
            stateValue = resolvedRedirectUri;
            authorizeUrl = clientOf(provider)
                    .buildAuthorizeUrl(config.withRedirectUri(resolvedRedirectUri), state);
        }

        stringRedisTemplate.opsForValue().set(
                AuthCacheKeys.oauthStateKey(provider.getCode(), state),
                stateValue,
                Duration.ofSeconds(ttlSeconds));

        Map<String, Object> data = new HashMap<>();
        data.put("provider", provider.getCode());
        data.put("authorizeUrl", authorizeUrl);
        data.put("mock", mock);
        return data;
    }

    @Override
    public Map<String, Object> handleCallback(String providerCode, String code, String state, String clientIp) {
        OAuthProvider provider = OAuthProvider.fromCode(providerCode);
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("缺少授权码 code");
        }
        if (state == null || state.isBlank()) {
            throw new IllegalArgumentException("缺少状态参数 state");
        }

        String stateKey = AuthCacheKeys.oauthStateKey(provider.getCode(), state.trim());
        String consumed = stringRedisTemplate.opsForValue().getAndDelete(stateKey);
        if (consumed == null) {
            throw new IllegalStateException("登录状态已失效或已使用，请重新发起授权");
        }

        OAuthUserProfile profile;
        if (properties.isMockEnabled(provider)) {
            profile = new OAuthUserProfile(
                    provider,
                    "mock_" + provider.getCode() + "_dev",
                    null,
                    provider.getDisplayName() + "测试用户",
                    null);
        } else {
            OAuthProperties.ProviderConfig config = properties.configOf(provider);
            if (!config.isConfigured()) {
                throw new IllegalStateException(provider.getDisplayName() + " 登录未配置：请设置 " + provider.getEnvHint());
            }
            String targetRedirectUri = "1".equals(consumed) || consumed.isBlank()
                    ? config.resolveRedirectUri(null)
                    : config.resolveRedirectUri(consumed);
            profile = clientOf(provider).fetchUserProfile(config.withRedirectUri(targetRedirectUri), code.trim());
        }

        Long userId = resolveOrCreateUser(profile);
        Users user = authMapper.selectByUserId(userId);
        if (user == null) {
            throw new IllegalStateException("绑定的本地账号不存在，请联系管理员");
        }

        Map<String, Object> loginData = new HashMap<>(authService.issueLogin(user, clientIp));
        loginData.put("provider", provider.getCode());
        if (profile.nickname() != null) {
            loginData.put("nickname", profile.nickname());
        }
        return loginData;
    }

    private OAuthProviderClient clientOf(OAuthProvider provider) {
        OAuthProviderClient client = clients.get(provider);
        if (client == null) {
            throw new IllegalStateException("未注册第三方登录客户端: " + provider.getCode());
        }
        return client;
    }

    /**
     * (provider, providerUid) 已绑定直接复用原用户；首次登录自动建号并写入 user_oauth。
     * 自动建号写随机 BCrypt 密码，防止该账号被直接拿去撞密码登录。
     */
    private Long resolveOrCreateUser(OAuthUserProfile profile) {
        if (profile == null || profile.providerUid() == null || profile.providerUid().isBlank()) {
            throw new IllegalArgumentException("第三方账号缺少唯一标识");
        }
        String providerCode = profile.provider().getCode();
        UserOAuth binding = userOAuthMapper.selectByProviderAndUid(providerCode, profile.providerUid());
        if (binding != null) {
            return binding.getUserId();
        }

        Users user = new Users();
        user.setUsername(profile.provider().getUsernamePrefix()
                + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        user.setPassword_hash(passwordEncoder.encode(UUID.randomUUID().toString()));
        authMapper.insertOAuthUser(user);

        UserOAuth record = new UserOAuth();
        record.setUserId(user.getId());
        record.setProvider(providerCode);
        record.setProviderUid(profile.providerUid());
        record.setUnionid(profile.unionid());
        record.setNickname(truncate(profile.nickname(), 64));
        record.setAvatarUrl(truncate(profile.avatarUrl(), 512));
        try {
            userOAuthMapper.insert(record);
        } catch (DuplicateKeyException e) {
            authMapper.deleteById(user.getId());
            UserOAuth existing = userOAuthMapper.selectByProviderAndUid(providerCode, profile.providerUid());
            if (existing != null) {
                return existing.getUserId();
            }
            throw e;
        }
        if (registeredUserCountService != null) {
            registeredUserCountService.evictCache();
        }
        log.info("[OAuth 登录] 首次登录自动建号 provider={} userId={} username={}",
                providerCode, user.getId(), user.getUsername());
        return user.getId();
    }

    private static String truncate(String raw, int maxLen) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}
