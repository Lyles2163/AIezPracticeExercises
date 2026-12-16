package org.leon.authmodule.service;

import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;

/**
 * 第三方 OAuth2 平台客户端抽象，便于扩展 GitHub / QQ 及单元测试隔离 HTTP。
 */
public interface OAuthProviderClient {

    OAuthProvider provider();

    /** 构造跳往第三方授权页的完整 URL */
    String buildAuthorizeUrl(OAuthProperties.ProviderConfig config, String state);

    /** 用一次性授权码 code 换取 access_token 并拉取第三方用户资料 */
    OAuthUserProfile fetchUserProfile(OAuthProperties.ProviderConfig config, String code);
}
