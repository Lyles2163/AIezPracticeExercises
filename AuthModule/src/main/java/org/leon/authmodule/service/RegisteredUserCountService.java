package org.leon.authmodule.service;

import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.config.AuthCacheKeys;
import org.leon.authmodule.mapper.AuthMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 累计注册用户总数查询服务（Cache-Aside：优先读 Redis，未命中查库回填，新注册后主动失效缓存）。
 * Redis 发生抖动或缓存值异常时降级直查数据库，避免影响首页展示与注册主链路。
 */
@Slf4j
@Service
public class RegisteredUserCountService {

    static final long DEFAULT_TTL_SECONDS = 300L;

    private enum CacheState {
        HIT,
        MISS,
        ERROR
    }

    private record CacheRead(CacheState state, long value) {
    }

    private final AuthMapper authMapper;
    private final StringRedisTemplate redisTemplate;
    private final Duration cacheTtl;
    private final Object rebuildLock = new Object();

    @Autowired
    public RegisteredUserCountService(
            AuthMapper authMapper,
            StringRedisTemplate redisTemplate,
            @Value("${auth.stats.user-count-ttl-seconds:300}") long cacheTtlSeconds) {
        this(authMapper, redisTemplate,
                Duration.ofSeconds(cacheTtlSeconds > 0 ? cacheTtlSeconds : DEFAULT_TTL_SECONDS));
    }

    public RegisteredUserCountService(
            AuthMapper authMapper,
            StringRedisTemplate redisTemplate,
            Duration cacheTtl) {
        this.authMapper = authMapper;
        this.redisTemplate = redisTemplate;
        this.cacheTtl = (cacheTtl != null && !cacheTtl.isNegative() && !cacheTtl.isZero())
                ? cacheTtl
                : Duration.ofSeconds(DEFAULT_TTL_SECONDS);
    }

    public long getRegisteredUserCount() {
        CacheRead first = readFromCache();
        if (first.state() == CacheState.HIT) {
            return first.value();
        }
        if (first.state() == CacheState.ERROR) {
            return Math.max(0L, authMapper.countUsers());
        }

        synchronized (rebuildLock) {
            CacheRead second = readFromCache();
            if (second.state() == CacheState.HIT) {
                return second.value();
            }

            long dbCount = Math.max(0L, authMapper.countUsers());
            if (second.state() == CacheState.MISS) {
                writeToCache(dbCount);
            }
            return dbCount;
        }
    }

    /**
     * 新用户注册落库后主动删除缓存，保证下次首页请求读到最新总数并按 TTL 重新回填。
     */
    public void evictCache() {
        try {
            redisTemplate.delete(AuthCacheKeys.userCountKey());
        } catch (Exception e) {
            log.warn("[注册人数缓存] 失效缓存失败，将依赖 TTL 自动收敛 key={}", AuthCacheKeys.userCountKey(), e);
        }
    }

    private CacheRead readFromCache() {
        String key = AuthCacheKeys.userCountKey();
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                return new CacheRead(CacheState.MISS, 0L);
            }
            long parsed = Long.parseLong(raw.trim());
            if (parsed < 0) {
                log.warn("[注册人数缓存] 缓存值为负数，忽略并回源查库 value={}", raw);
                return new CacheRead(CacheState.MISS, 0L);
            }
            return new CacheRead(CacheState.HIT, parsed);
        } catch (NumberFormatException e) {
            log.warn("[注册人数缓存] 缓存值格式非法，忽略并回源查库 key={}", key, e);
            return new CacheRead(CacheState.MISS, 0L);
        } catch (Exception e) {
            log.warn("[注册人数缓存] 读取 Redis 失败，降级查库 key={}", key, e);
            return new CacheRead(CacheState.ERROR, 0L);
        }
    }

    private void writeToCache(long count) {
        String key = AuthCacheKeys.userCountKey();
        try {
            redisTemplate.opsForValue().set(key, Long.toString(count), cacheTtl);
        } catch (Exception e) {
            log.warn("[注册人数缓存] 写入 Redis 失败，不影响本次返回 key={} count={}", key, count, e);
        }
    }
}
