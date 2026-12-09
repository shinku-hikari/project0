package com.heima.item.cache;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.json.JSONUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.heima.common.metrics.BusinessMetrics;
import com.heima.item.domain.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 商品多级缓存：L1 Caffeine 本地缓存 + L2 Redis 集群。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ItemCacheService {

    private static final String ITEM_KEY_PREFIX = "item:";
    private static final String INVALIDATE_TOPIC = "item:cache:invalidate";
    private static final long NEGATIVE_TTL_SECONDS = 60;

    private final StringRedisTemplate redisTemplate;
    private final RedissonClient redissonClient;
    private final BusinessMetrics businessMetrics;

    // 【新增】Caffeine：进程内高性能缓存。
    // maximumSize 控制内存占用，expireAfterWrite 让 L1 最多陈旧 5 秒。
    private final Cache<Long, ItemDTO> localCache = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(5, TimeUnit.SECONDS)
            .build();

    private RTopic invalidationTopic;

    /**
     * 订阅缓存失效广播。
     */
    // 【新增】@PostConstruct：Bean 初始化完成后订阅 Redis topic。
    @PostConstruct
    public void subscribeInvalidation() {
        invalidationTopic = redissonClient.getTopic(INVALIDATE_TOPIC);
        // 【新增】RTopic.addListener：Redisson 的发布订阅 API。
        // 其他实例更新库存后广播商品 id，本实例收到后删除自己的 L1 缓存。
        invalidationTopic.addListener(Long.class, (channel, itemId) -> localCache.invalidate(itemId));
    }

    /**
     * 查询 L1 本地缓存。
     */
    public ItemDTO getL1(Long id) {
        return localCache.getIfPresent(id);
    }

    /**
     * 查询 L2 Redis 缓存。
     */
    public L2Value getL2(Long id) {
        String json = redisTemplate.opsForValue().get(ITEM_KEY_PREFIX + id);
        if (json == null) {
            return L2Value.miss();
        }
        if (json.isEmpty()) {
            return L2Value.negative();
        }
        return L2Value.hit(JSONUtil.toBean(json, ItemDTO.class));
    }

    /**
     * 写入 L1 和 L2。
     */
    public void put(Long id, ItemDTO item) {
        // 【新增】随机 TTL：在 30~39 分钟之间抖动，避免同一时刻大量缓存同时过期。
        int ttlMinutes = 30 + RandomUtil.randomInt(10);
        redisTemplate.opsForValue().set(ITEM_KEY_PREFIX + id, JSONUtil.toJsonStr(item), ttlMinutes, TimeUnit.MINUTES);
        localCache.put(id, item);
    }

    /**
     * 回填 L1，不重写 L2。
     */
    public void putL1(Long id, ItemDTO item) {
        localCache.put(id, item);
    }

    /**
     * 写入空值缓存，防止缓存穿透。
     */
    public void putNegative(Long id) {
        redisTemplate.opsForValue().set(ITEM_KEY_PREFIX + id, "", NEGATIVE_TTL_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * 删除缓存并广播 L1 失效。
     */
    public void evict(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        localCache.invalidateAll(ids);
        List<String> keys = ids.stream()
                .map(id -> ITEM_KEY_PREFIX + id)
                .collect(Collectors.toList());
        redisTemplate.delete(keys);

        // 【新增】RTopic.publish：通知所有 item-service 实例删除各自的 L1 缓存。
        for (Long id : ids) {
            invalidationTopic.publish(id);
        }
        businessMetrics.cacheInvalidate();
    }

    /**
     * L2 查询结果：区分未命中、空值缓存和正常值。
     */
    public static class L2Value {

        private final boolean present;
        private final ItemDTO value;

        private L2Value(boolean present, ItemDTO value) {
            this.present = present;
            this.value = value;
        }

        public static L2Value miss() {
            return new L2Value(false, null);
        }

        public static L2Value negative() {
            return new L2Value(true, null);
        }

        public static L2Value hit(ItemDTO value) {
            return new L2Value(true, value);
        }

        public boolean isPresent() {
            return present;
        }

        public ItemDTO getValue() {
            return value;
        }
    }
}
