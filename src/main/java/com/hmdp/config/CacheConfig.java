package com.hmdp.config;

import com.hmdp.cache.CacheInvalidationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import static com.hmdp.Constant.RedisConstant.CACHE_INVALIDATE_CHANNEL;

/**
 * 多级缓存的装配:把失效广播的接收方挂到 Redis 订阅容器上。
 */
@Configuration
public class CacheConfig {

    /**
     * 声明 Redis 订阅容器并订阅失效频道。
     *
     * <p>Spring Boot 2.3 的 RedisAutoConfiguration 只自动配置了 RedisTemplate 与
     * StringRedisTemplate,并不包含 RedisMessageListenerContainer,所以这个容器必须自己声明。
     */
    @Bean
    public RedisMessageListenerContainer cacheInvalidationContainer(
            RedisConnectionFactory connectionFactory,
            CacheInvalidationListener cacheInvalidationListener) {
        //简单来说就做两步,首先注册container,然后连接工厂直接使用bean中提供的,注入自己的listener,以及监听频道
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(cacheInvalidationListener, new ChannelTopic(CACHE_INVALIDATE_CHANNEL));
        return container;
    }
}
