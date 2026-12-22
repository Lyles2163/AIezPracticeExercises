package org.leon.usermodule.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 个人档案读缓存门面。与 PracticeModule 的 PracticeCache 同口径：
 * 缓存是加速器不是真相源，Redis 故障一律降级回源，写路径主动失效。
 * 值与 PracticeModule 共用 ez:v1: 前缀规范，但连的是 database=2，互不干扰。
 */
@Slf4j
@Component
public class ProfileCache {

    private static final String NULL_SENTINEL = "__NULL__";

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public ProfileCache(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    public <T> T get(String key, Class<T> type) {
        String raw = read(key);
        if (raw == null) {
            return null;
        }
        try {
            return mapper.readValue(raw, type);
        } catch (Exception e) {
            log.warn("档案缓存反序列化失败，降级回源 key={} err={}", key, e.getMessage());
            return null;
        }
    }

    public <T> T get(String key, TypeReference<T> type) {
        String raw = read(key);
        if (raw == null) {
            return null;
        }
        try {
            return mapper.readValue(raw, type);
        } catch (Exception e) {
            log.warn("档案缓存反序列化失败，降级回源 key={} err={}", key, e.getMessage());
            return null;
        }
    }

    public void set(String key, Object value, Duration ttl) {
        try {
            String raw = value == null ? NULL_SENTINEL : mapper.writeValueAsString(value);
            redis.opsForValue().set(key, raw, ttl);
        } catch (Exception e) {
            log.warn("档案缓存写入失败，忽略 key={} err={}", key, e.getMessage());
        }
    }

    public void evict(String... keys) {
        if (keys == null) return;
        try {
            for (String key : keys) {
                if (key != null) redis.delete(key);
            }
        } catch (Exception e) {
            log.warn("档案缓存失效失败，忽略 err={}", e.getMessage());
        }
    }

    public void evictPrefix(String prefix) {
        try {
            List<String> keys = new ArrayList<>();
            ScanOptions options = ScanOptions.scanOptions().match(prefix + "*").count(500).build();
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
            if (!keys.isEmpty()) redis.delete(keys);
        } catch (Exception e) {
            log.warn("档案缓存前缀失效失败，忽略 prefix={} err={}", prefix, e.getMessage());
        }
    }

    private String read(String key) {
        try {
            String raw = redis.opsForValue().get(key);
            return NULL_SENTINEL.equals(raw) ? null : raw;
        } catch (Exception e) {
            log.warn("档案缓存读取失败，降级回源 key={} err={}", key, e.getMessage());
            return null;
        }
    }
}
