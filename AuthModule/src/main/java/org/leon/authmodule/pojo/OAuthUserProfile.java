package org.leon.authmodule.pojo;

/**
 * 从第三方 OAuth2 平台换取到的最小用户资料。
 */
public record OAuthUserProfile(
        OAuthProvider provider,
        String providerUid,
        String unionid,
        String nickname,
        String avatarUrl) {
}
