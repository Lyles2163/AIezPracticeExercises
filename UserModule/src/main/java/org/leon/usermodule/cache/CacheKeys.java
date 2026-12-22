package org.leon.usermodule.cache;

import java.time.Duration;

/** UserModule 缓存 key 与 TTL，前缀与 PracticeModule 的 CacheKeys 保持同一规范 */
public final class CacheKeys {

    private static final String ROOT = "ez:v1:";
    public static final String USER_PROFILE = ROOT + "user:profile:";

    /** 档案含 lastLoginAt 等会由登录侧更新的字段，TTL 不宜长 */
    public static final Duration PROFILE_TTL = Duration.ofSeconds(60);

    private CacheKeys() {
    }

    public static String profile(Long userId) {
        return USER_PROFILE + userId;
    }

    public static String profile(String username) {
        return USER_PROFILE + "name:" + username;
    }
}
