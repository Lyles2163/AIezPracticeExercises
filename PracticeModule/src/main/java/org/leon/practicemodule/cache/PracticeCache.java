package org.leon.practicemodule.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 本模块读缓存的统一门面。
 *
 * 设计口径（与 UserIdentityServiceImpl 一致）：缓存是加速器，不是真相源。
 * 任何 Redis 故障都降级为「回源查库」，绝不把异常抛到业务链路上；
 * 写路径通过 evict* 主动失效，保证下架/编辑/作答后不会读到旧值。
 *
 * 值统一存 JSON 字符串：不依赖 GenericJackson2JsonRedisSerializer 的类型头，
 * 跨模块（UserModule / AIModule 用同一套 key 规范）也能读，且便于 redis-cli 肉眼排查。
 */
@Slf4j
@Component
public class PracticeCache {

    /** 空值哨兵：防止不存在的 id 被反复穿透到 DB */
    static final String NULL_SENTINEL = "__NULL__";

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public PracticeCache(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    /** 序列化工具：复用全局 ObjectMapper，避免调用方各自 new */
    public String toJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("缓存序列化失败 err={}", e.getMessage());
            return null;
        }
    }

    /** 读缓存；未命中、命中空值哨兵、反序列化失败、Redis 故障一律返回 null */
    public <T> T get(String key, Class<T> type) {
        String raw = readRaw(key);
        if (raw == null || NULL_SENTINEL.equals(raw)) {
            return null;
        }
        return parse(raw, type, key);
    }

    public <T> T get(String key, TypeReference<T> type) {
        String raw = readRaw(key);
        if (raw == null || NULL_SENTINEL.equals(raw)) {
            return null;
        }
        return parse(raw, type, key);
    }

    /**
     * 读缓存，未命中则回源并回填。Redis 故障时等价于直接调用 loader。
     * 命中空值哨兵时直接短路返回 null，不再回源查库。
     */
    public <T> T getOrLoad(String key, Class<T> type, Duration ttl, Supplier<T> loader) {
        String raw = readRaw(key);
        if (NULL_SENTINEL.equals(raw)) {
            return null;
        }
        if (raw != null) {
            T cached = parse(raw, type, key);
            if (cached != null) {
                return cached;
            }
        }
        T loaded = loader.get();
        set(key, loaded, ttl);
        return loaded;
    }

    public <T> T getOrLoad(String key, TypeReference<T> type, Duration ttl, Supplier<T> loader) {
        String raw = readRaw(key);
        if (NULL_SENTINEL.equals(raw)) {
            return null;
        }
        if (raw != null) {
            T cached = parse(raw, type, key);
            if (cached != null) {
                return cached;
            }
        }
        T loaded = loader.get();
        set(key, loaded, ttl);
        return loaded;
    }

    public void set(String key, Object value, Duration ttl) {
        try {
            String raw = value == null ? NULL_SENTINEL : mapper.writeValueAsString(value);
            long seconds = value == null ? Math.min(ttl.getSeconds(), 60) : ttl.getSeconds();
            redis.opsForValue().set(key, raw, Duration.ofSeconds(Math.max(1, seconds)));
        } catch (Exception e) {
            log.warn("缓存写入失败，忽略 key={} err={}", key, e.getMessage());
        }
    }

    public boolean exists(String key) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(key));
        } catch (Exception e) {
            log.warn("缓存判存失败，降级 false key={} err={}", key, e.getMessage());
            return false;
        }
    }

    /** 读 Hash 单字段原始字符串 */
    public String hGetRaw(String key, String field) {
        if (key == null || field == null) {
            return null;
        }
        try {
            Object val = redis.opsForHash().get(key, field);
            return val == null ? null : val.toString();
        } catch (Exception e) {
            log.warn("Hash 读取失败，降级回源 key={} field={} err={}", key, field, e.getMessage());
            return null;
        }
    }

    /** 读 Hash 单字段并反序列化（O(1) 取单题） */
    public <T> T hGet(String key, String field, Class<T> type) {
        String raw = hGetRaw(key, field);
        if (raw == null || NULL_SENTINEL.equals(raw)) {
            return null;
        }
        return parse(raw, type, key + "#" + field);
    }

    /** 一次 HMGET 批量读 Hash 多字段，返回与 fields 一一对应的列表（缺失位为 null） */
    public <T> List<T> hMultiGet(String key, List<String> fields, Class<T> type) {
        if (fields == null || fields.isEmpty()) {
            return List.of();
        }
        try {
            List<Object> hashKeys = new ArrayList<>(fields);
            List<Object> rawList = redis.opsForHash().multiGet(key, hashKeys);
            List<T> result = new ArrayList<>(fields.size());
            if (rawList == null || rawList.isEmpty()) {
                return Collections.nCopies(fields.size(), null);
            }
            for (int i = 0; i < fields.size(); i++) {
                Object rawObj = i < rawList.size() ? rawList.get(i) : null;
                if (rawObj == null) {
                    result.add(null);
                    continue;
                }
                String raw = rawObj.toString();
                if (NULL_SENTINEL.equals(raw)) {
                    result.add(null);
                } else {
                    result.add(parse(raw, type, key + "#" + fields.get(i)));
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Hash 批量读取失败，降级回源 key={} size={} err={}", key, fields.size(), e.getMessage());
            return null;
        }
    }

    /** 批量删除 Hash 字段（1 次 HDEL RTT） */
    public void hDelete(String key, String... fields) {
        if (key == null || fields == null || fields.length == 0) {
            return;
        }
        List<Object> clean = new ArrayList<>(fields.length);
        for (String f : fields) {
            if (f != null) {
                clean.add(f);
            }
        }
        if (clean.isEmpty()) {
            return;
        }
        try {
            redis.opsForHash().delete(key, clean.toArray());
        } catch (Exception e) {
            log.warn("Hash 删除字段失败，忽略 key={} err={}", key, e.getMessage());
        }
    }

    public void hDelete(String key, Collection<String> fields) {
        if (key == null || fields == null || fields.isEmpty()) {
            return;
        }
        List<Object> clean = new ArrayList<>(fields.size());
        for (String f : fields) {
            if (f != null) {
                clean.add(f);
            }
        }
        if (clean.isEmpty()) {
            return;
        }
        try {
            redis.opsForHash().delete(key, clean.toArray());
        } catch (Exception e) {
            log.warn("Hash 批量删除字段失败，忽略 key={} err={}", key, e.getMessage());
        }
    }

    /**
     * 一次 Pipeline 原子替换某科目的全部缓存（目录 + 整科题库 Hash + 题号反查索引）。
     * 先 DEL 旧 Hash 再 HMSET，防止删题/下架后旧 field 残留。
     */
    public boolean writeSubjectBank(String indexKey,
                                    String indexJson,
                                    String bankKey,
                                    Map<String, String> bankEntries,
                                    String q2SubjKey,
                                    Map<String, String> q2SubjEntries,
                                    Duration bankTtl,
                                    Duration q2SubjTtl) {
        if (indexKey == null || indexJson == null || bankKey == null) {
            return false;
        }
        long bankSeconds = Math.max(1L, bankTtl.getSeconds());
        long q2SubjSeconds = Math.max(1L, q2SubjTtl.getSeconds());
        try {
            byte[] indexKeyBytes = indexKey.getBytes(StandardCharsets.UTF_8);
            byte[] indexValBytes = indexJson.getBytes(StandardCharsets.UTF_8);
            byte[] bankKeyBytes = bankKey.getBytes(StandardCharsets.UTF_8);
            Map<byte[], byte[]> bankBytesMap = toByteMap(bankEntries);
            byte[] q2SubjKeyBytes = q2SubjKey == null ? null : q2SubjKey.getBytes(StandardCharsets.UTF_8);
            Map<byte[], byte[]> q2SubjBytesMap = toByteMap(q2SubjEntries);

            redis.executePipelined((RedisCallback<Object>) conn -> {
                conn.keyCommands().del(bankKeyBytes);
                if (!bankBytesMap.isEmpty()) {
                    conn.hashCommands().hMSet(bankKeyBytes, bankBytesMap);
                    conn.keyCommands().expire(bankKeyBytes, bankSeconds);
                }
                conn.stringCommands().setEx(indexKeyBytes, bankSeconds, indexValBytes);
                if (q2SubjKeyBytes != null && !q2SubjBytesMap.isEmpty()) {
                    conn.hashCommands().hMSet(q2SubjKeyBytes, q2SubjBytesMap);
                    conn.keyCommands().expire(q2SubjKeyBytes, q2SubjSeconds);
                }
                return null;
            });
            return true;
        } catch (Exception e) {
            log.warn("整科题库缓存写入失败，忽略 bankKey={} err={}", bankKey, e.getMessage());
            return false;
        }
    }

    /** 批量删除指定 key（1 次 DEL RTT，不再循环逐个发命令） */
    public void evict(String... keys) {
        if (keys == null || keys.length == 0) {
            return;
        }
        List<String> valid = new ArrayList<>(keys.length);
        for (String key : keys) {
            if (key != null && !key.isEmpty()) {
                valid.add(key);
            }
        }
        if (valid.isEmpty()) {
            return;
        }
        try {
            redis.delete(valid);
        } catch (Exception e) {
            log.warn("缓存失效失败，忽略 err={}", e.getMessage());
        }
    }

    /**
     * 按前缀失效。用 SCAN 而非 KEYS：KEYS 会阻塞 Redis 主线程，在管理端批量导入时尤其危险。
     * 只在写路径的低频操作（导入、删除科目）里调用，绝不进刷题/交题高频链路。
     */
    public void evictPrefix(String prefix) {
        try {
            List<String> keys = new ArrayList<>();
            ScanOptions options = ScanOptions.scanOptions().match(prefix + "*").count(500).build();
            // 手动拿的 connection 必须显式关掉，否则每次失效都泄漏一条 Lettuce 连接
            RedisConnection conn = redis.getConnectionFactory().getConnection();
            try (Cursor<byte[]> cursor = conn.scan(options)) {
                while (cursor.hasNext()) {
                    keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                    if (keys.size() >= 500) {
                        redis.delete(keys);
                        keys.clear();
                    }
                }
            } finally {
                conn.close();
            }
            if (!keys.isEmpty()) {
                redis.delete(keys);
            }
        } catch (Exception e) {
            log.warn("缓存前缀失效失败，忽略 prefix={} err={}", prefix, e.getMessage());
        }
    }

    private static Map<byte[], byte[]> toByteMap(Map<String, String> entries) {
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<byte[], byte[]> out = new LinkedHashMap<>(entries.size());
        for (Map.Entry<String, String> e : entries.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) {
                out.put(e.getKey().getBytes(StandardCharsets.UTF_8),
                        e.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private String readRaw(String key) {
        try {
            return redis.opsForValue().get(key);
        } catch (Exception e) {
            log.warn("缓存读取失败，降级回源 key={} err={}", key, e.getMessage());
            return null;
        }
    }

    private <T> T parse(String raw, Class<T> type, String key) {
        try {
            return mapper.readValue(raw, type);
        } catch (Exception e) {
            log.warn("缓存反序列化失败，降级回源 key={} err={}", key, e.getMessage());
            return null;
        }
    }

    private <T> T parse(String raw, TypeReference<T> type, String key) {
        try {
            return mapper.readValue(raw, type);
        } catch (Exception e) {
            log.warn("缓存反序列化失败，降级回源 key={} err={}", key, e.getMessage());
            return null;
        }
    }
}
