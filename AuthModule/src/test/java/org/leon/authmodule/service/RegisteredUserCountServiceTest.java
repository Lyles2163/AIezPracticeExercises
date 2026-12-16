package org.leon.authmodule.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.leon.authmodule.config.AuthCacheKeys;
import org.leon.authmodule.mapper.AuthMapper;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegisteredUserCountServiceTest {

    private static final Duration TTL = Duration.ofSeconds(300);

    @Mock
    private AuthMapper authMapper;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private RegisteredUserCountService service;

    @BeforeEach
    void setUp() {
        service = new RegisteredUserCountService(authMapper, redisTemplate, TTL);
    }

    @Test
    @DisplayName("Redis 命中时直接返回缓存值，不查数据库")
    void returnsCachedCountWithoutQueryingDb() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AuthCacheKeys.userCountKey())).thenReturn("42");

        long count = service.getRegisteredUserCount();

        assertEquals(42L, count);
        verifyNoInteractions(authMapper);
    }

    @Test
    @DisplayName("Redis 未命中时查数据库并按 TTL 回填缓存")
    void queriesDbAndPopulatesCacheOnMiss() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AuthCacheKeys.userCountKey())).thenReturn(null);
        when(authMapper.countUsers()).thenReturn(18L);

        long count = service.getRegisteredUserCount();

        assertEquals(18L, count);
        verify(authMapper, times(1)).countUsers();
        verify(valueOperations).set(AuthCacheKeys.userCountKey(), "18", TTL);
    }

    @Test
    @DisplayName("Redis 缓存值非法或为负数时自动回源查库并覆盖修复")
    void recoversFromCorruptedCacheValue() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AuthCacheKeys.userCountKey())).thenReturn("not-a-number");
        when(authMapper.countUsers()).thenReturn(25L);

        long count = service.getRegisteredUserCount();

        assertEquals(25L, count);
        verify(authMapper, times(1)).countUsers();
        verify(valueOperations).set(AuthCacheKeys.userCountKey(), "25", TTL);
    }

    @Test
    @DisplayName("Redis 读取异常时快速降级直查数据库")
    void fallsBackToDbWhenRedisReadFails() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AuthCacheKeys.userCountKey())).thenThrow(new RuntimeException("redis down"));
        when(authMapper.countUsers()).thenReturn(31L);

        long count = service.getRegisteredUserCount();

        assertEquals(31L, count);
        verify(authMapper, times(1)).countUsers();
        verify(valueOperations, times(1)).get(AuthCacheKeys.userCountKey());
    }

    @Test
    @DisplayName("Redis 回填写入异常时仍返回数据库结果")
    void returnsDbCountWhenCacheWriteFails() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AuthCacheKeys.userCountKey())).thenReturn(null);
        when(authMapper.countUsers()).thenReturn(15L);
        doThrow(new RuntimeException("redis write error"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));

        long count = service.getRegisteredUserCount();

        assertEquals(15L, count);
        verify(authMapper, times(1)).countUsers();
    }

    @Test
    @DisplayName("evictCache 删除对应缓存键，并在 Redis 异常时不抛错")
    void evictCacheDeletesKeyAndToleratesFailure() {
        service.evictCache();
        verify(redisTemplate).delete(AuthCacheKeys.userCountKey());

        doThrow(new RuntimeException("redis down")).when(redisTemplate).delete(AuthCacheKeys.userCountKey());
        assertDoesNotThrow(() -> service.evictCache());
    }
}
