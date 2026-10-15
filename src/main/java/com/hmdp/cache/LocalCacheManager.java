package com.hmdp.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

import static com.hmdp.Constant.RedisConstant.LOCAL_CACHE_MAX_SIZE;
import static com.hmdp.Constant.RedisConstant.LOCAL_CACHE_TTL_MINUTES;

/**
 * 多级缓存的 L1 层:基于 Caffeine 的进程内缓存。
 *
 * <p>对外提供 key 粒度的读写与失效。读写在 JVM 内存里完成,不产生网络开销,
 * 因此能挡掉绝大部分重复查询;代价是每个实例各存一份,修改数据后需要
 * {@link CacheInvalidationPublisher} 广播失效,否则别的实例会一直读到旧值。
 *
 * <p>缓存值是 {@link LocalCacheEntry},额外携带逻辑过期时间供调用方判断。
 */
@Component
public class LocalCacheManager {

    private final Cache<String, Object> cache;

    public LocalCacheManager() {
        this.cache = Caffeine.newBuilder()
                // 容量上限:超出后按 W-TinyLFU 策略淘汰,防止冷数据把内存吃满
                .maximumSize(LOCAL_CACHE_MAX_SIZE)
                // 写入后过期:广播丢失时的兜底,保证实例间最终一致
                .expireAfterWrite(LOCAL_CACHE_TTL_MINUTES, TimeUnit.MINUTES)
                // 开启统计:不开启的话 stats() 各项恒为 0,无法观测命中率
                .recordStats()
                .build();
    }

    /** 读取本地缓存,未命中返回 null。 */
    @SuppressWarnings("unchecked")
    public <T> LocalCacheEntry<T> get(String key) {
        return (LocalCacheEntry<T>) cache.getIfPresent(key);
    }

    /** 写入本地缓存。 */
    public void put(String key, LocalCacheEntry<?> entry) {
        cache.put(key, entry);
    }

    /** 失效单个 key 的本地缓存。 */
    public void invalidate(String key) {
        cache.invalidate(key);
    }

    /** 清空全部本地缓存。 */
    public void invalidateAll() {
        cache.invalidateAll();
    }

    /** 命中率等统计信息,用于观测 L1 的拦截效果。 */
    public CacheStats stats() {
        return cache.stats();
    }
}
