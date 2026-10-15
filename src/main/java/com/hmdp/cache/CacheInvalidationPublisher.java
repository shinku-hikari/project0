package com.hmdp.cache;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import static com.hmdp.Constant.RedisConstant.CACHE_INVALIDATE_CHANNEL;

/**
 * 多级缓存的失效广播发送方。
 *
 * <p>L1 本地缓存存在于各自 JVM 内,Redis 删不掉它。所以修改数据后必须广播一条失效消息,
 * 让所有实例(包括发布者自己)清掉对应的 L1 条目。
 */
@Component
public class CacheInvalidationPublisher {

    private final StringRedisTemplate redisTemplate;

    public CacheInvalidationPublisher(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 广播某个 key 的失效消息。
     *
     * <p>用 Redis 的 PUBLISH 而不是 Stream 之类的可靠队列:失效通知要的是「快」,
     * 且天然不需要重放 —— 错过广播的实例,其本地数据由 L1 自身的 TTL 兜底过期。
     */
    public void publish(String key) {
        redisTemplate.convertAndSend(CACHE_INVALIDATE_CHANNEL, key);
    }
}
