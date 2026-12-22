package org.leon.aimodule.cache;

import java.time.Duration;

/** AIModule 缓存 key 与 TTL，前缀与 PracticeModule 的 CacheKeys 保持同一规范 */
public final class AiCacheKeys {

    private static final String ROOT = "ez:v1:";
    public static final String AI_PROVIDERS = ROOT + "ai:providers:";
    public static final String AI_MODELS = ROOT + "ai:models:";
    public static final String AI_KB_DOCS = ROOT + "ai:kbdocs:";

    /** 设置页配置读多写少，写路径主动失效 */
    public static final Duration CONFIG_TTL = Duration.ofMinutes(10);
    /** 文档列表带入库状态，会随异步入库变化，短 TTL */
    public static final Duration LIST_TTL = Duration.ofSeconds(60);

    private AiCacheKeys() {
    }

    public static String providers(String userName) {
        return AI_PROVIDERS + userName;
    }

    public static String models(String userName) {
        return AI_MODELS + userName;
    }

    public static String kbDocs(String suffix) {
        return AI_KB_DOCS + suffix;
    }
}
