package org.leon.authmodule.service;

import java.util.Map;

/**
 * 统一第三方 OAuth2（GitHub / QQ）登录服务。
 */
public interface OAuthLoginService {

    /** 生成防 CSRF state 并返回对应平台的授权链接（默认取首个配置的回调地址） */
    default Map<String, Object> createAuthorizeUrl(String providerCode) {
        return createAuthorizeUrl(providerCode, null);
    }

    /** 生成防 CSRF state 并返回对应平台的授权链接（requestedRedirectUri 必须在配置白名单内） */
    Map<String, Object> createAuthorizeUrl(String providerCode, String requestedRedirectUri);

    /** 校验并消费 state，用 code 换取第三方身份并签发 JWT 登录态 */
    Map<String, Object> handleCallback(String providerCode, String code, String state, String clientIp);
}
