package org.leon.practicemodule.cache;

import java.time.Duration;

/**
 * 缓存 key 与 TTL 的唯一登记处。所有模块（Practice/User/AI）共用同一套前缀，
 * 但各自连的 Redis database 不同，见各模块 application.yaml 的 spring.data.redis.database。
 *
 * 为什么标版本号 v1：将来改缓存值的结构时整体换前缀，旧 key 靠 TTL 自然回收，
 * 不会出现「新代码反序列化旧 JSON」导致的整片降级回源。
 */
public final class CacheKeys {

    private static final String ROOT = "ez:v1:";
    /** v2 键空间：按科目整库批量缓存（目录 + 科目 Hash + 题号反查 + 重置水位） */
    private static final String ROOT_V2 = "ez:v2:";

    /** 题目展示快照（旧版单题 key，保留供兼容失效，不再写入） */
    public static final String QUESTION = ROOT + "q:";
    /** 题目在本科目内的位置序号（旧版单题 key，保留供兼容失效，不再写入） */
    public static final String QUESTION_POS = ROOT + "qpos:";
    /** 按科目缓存的轻量有序目录（JSON 数组，含 questionId/index/type/difficulty/tags） */
    public static final String SUBJECT_BANK_PREFIX = ROOT_V2 + "subj:";
    /** 题号 -> 科目 ID 的全局 Hash 索引（只传 questionId 时 O(1) 定位所属科目） */
    public static final String Q2SUBJ = ROOT_V2 + "q2subj";
    /** 用户在某科目的无损重置水位 */
    public static final String RESET_WATERMARK = ROOT_V2 + "watermark:";
    /** 科目可见性视图 */
    public static final String SUBJECT = ROOT + "subj:";
    /** 科目启用题数 */
    public static final String SUBJECT_COUNT = ROOT + "subjcnt:";
    /** 科目列表（含用户维度统计） */
    public static final String SUBJECT_LIST = ROOT + "subjlist:";
    /** 个人活跃热力图 */
    public static final String ACTIVITY = ROOT + "activity:";
    /** 班级概览 */
    public static final String CLASS_OVERVIEW = ROOT + "class:overview:";
    /** 班级详情 */
    public static final String CLASS_DETAIL = ROOT + "class:detail:";
    /** 帖子流 */
    public static final String POST_FEED = ROOT + "posts:feed:";
    /** 班级排行榜 */
    public static final String LEADERBOARD = ROOT + "leaderboard:";
    /** 用户档案 */
    public static final String USER_PROFILE = ROOT + "user:profile:";
    /** AI 供应商列表 */
    public static final String AI_PROVIDERS = ROOT + "ai:providers:";
    /** AI 模型目录 */
    public static final String AI_MODELS = ROOT + "ai:models:";
    /** AI 知识库文档列表 */
    public static final String AI_KB_DOCS = ROOT + "ai:kbdocs:";

    /** 公开/过审共享题库：全站复用、命中率高，TTL 设为 2 小时 */
    public static final Duration PUBLIC_BANK_TTL = Duration.ofHours(2);
    /** 个人题库：进科首次按需整科加载，30 分钟自然回收避免挤占 128MB Redis */
    public static final Duration PERSONAL_BANK_TTL = Duration.ofMinutes(30);
    /** 题号反查科目的 Hash 索引 TTL（每次写入整科时顺带续期） */
    public static final Duration Q2SUBJ_TTL = Duration.ofHours(24);
    /** 题目/科目这类几乎不变的内容，缓存久一点，靠写路径主动失效保证正确性 */
    public static final Duration CONTENT_TTL = Duration.ofMinutes(30);
    /** 可见性/计数这类会随管理端操作变化的元数据 */
    public static final Duration META_TTL = Duration.ofMinutes(10);
    /** 带用户维度或社交动态的读结果，短 TTL 兜住「失效漏了」的最坏情况 */
    public static final Duration DYNAMIC_TTL = Duration.ofSeconds(60);
    /** 统计类聚合，短 TTL + 答题后主动失效 */
    public static final Duration STATS_TTL = Duration.ofSeconds(90);

    private CacheKeys() {
    }

    public static String subjectIndex(long subjectId) {
        return SUBJECT_BANK_PREFIX + subjectId + ":index";
    }

    public static String subjectBank(long subjectId) {
        return SUBJECT_BANK_PREFIX + subjectId + ":bank";
    }

    public static String resetWatermark(long userId, long subjectId) {
        return RESET_WATERMARK + userId + ":" + subjectId;
    }

    public static String question(long questionId) {
        return QUESTION + questionId;
    }

    public static String questionPos(long questionId) {
        return QUESTION_POS + questionId;
    }

    public static String subject(long subjectId) {
        return SUBJECT + subjectId;
    }

    public static String subjectCount(long subjectId) {
        return SUBJECT_COUNT + subjectId;
    }

    public static String subjectList(long userId) {
        return SUBJECT_LIST + userId;
    }

    public static String activity(long userId, Integer year) {
        return ACTIVITY + userId + ":" + (year == null ? "rolling" : year);
    }

    public static String classOverview(long userId) {
        return CLASS_OVERVIEW + userId;
    }

    public static String postFeed(String suffix) {
        return POST_FEED + suffix;
    }

    public static String leaderboard(long classId, String window) {
        return LEADERBOARD + classId + ":" + window;
    }

    public static String userProfile(long userId) {
        return USER_PROFILE + userId;
    }

    public static String userProfile(String username) {
        return USER_PROFILE + "name:" + username;
    }
}
