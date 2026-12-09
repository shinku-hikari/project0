package com.hmdp.cache;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * L1 缓存条目的逻辑过期判定。不依赖 Redis 与 MySQL。
 */
class LocalCacheEntryTest {

    @Test
    @DisplayName("过期时间在当前时间之后 → 未过期")
    void shouldNotBeExpired() {
        LocalCacheEntry<String> entry =
                new LocalCacheEntry<>("v", LocalDateTime.now().plusSeconds(30));
        assertFalse(entry.isExpired());
    }

    @Test
    @DisplayName("过期时间在当前时间之前 → 已过期")
    void shouldBeExpired() {
        LocalCacheEntry<String> entry =
                new LocalCacheEntry<>("v", LocalDateTime.now().minusSeconds(1));
        assertTrue(entry.isExpired());
    }

    @Test
    @DisplayName("getValue 与 getExpireTime 原样返回构造时的值")
    void shouldKeepValueAndExpireTime() {
        LocalDateTime expireTime = LocalDateTime.now().plusMinutes(1).withNano(0);
        LocalCacheEntry<String> entry = new LocalCacheEntry<>("hello", expireTime);

        assertEquals("hello", entry.getValue());
        assertEquals(expireTime, entry.getExpireTime());
    }
}
