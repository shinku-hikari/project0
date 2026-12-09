package com.hmdp.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 多级缓存的失效广播接收方。收到消息后清掉本实例对应的 L1 条目。
 *
 * <p>由 {@code config/CacheConfig} 注册到 Redis 订阅容器上,容器负责订阅频道
 * {@code cache:invalidate} 并在消息到达时回调 {@link #onMessage}。
 */
@Slf4j
@Component
public class CacheInvalidationListener implements MessageListener {

    private final LocalCacheManager localCacheManager;

    public CacheInvalidationListener(LocalCacheManager localCacheManager) {
        this.localCacheManager = localCacheManager;
    }

    /**
     * 消息体是 UTF-8 编码的缓存 key。
     *
     * <p>注意:这里拿到的是原始字节数组,不会经过 RedisTemplate 配置的序列化器,
     * 必须自己按 UTF-8 解码,否则 key 会带着序列化后的前缀而匹配不上。
     */
    //监听到消息对消息的处理
    @Override
    public void onMessage(Message message, byte[] pattern) {
        String key = new String(message.getBody(), StandardCharsets.UTF_8);
        localCacheManager.invalidate(key);
        log.debug("[多级缓存] 收到失效广播,已清理本地缓存: {}", key);
    }
}
