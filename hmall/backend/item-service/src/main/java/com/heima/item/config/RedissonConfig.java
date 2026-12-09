package com.heima.item.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.ClusterServersConfig;
import org.redisson.config.Config;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Redisson 配置：创建 RedissonClient，用于分布式锁和缓存失效广播。
 */
@Configuration
public class RedissonConfig {

    /**
     * 根据 Spring Redis 配置创建 Redisson 客户端。
     */
    // 【新增】Redisson.create：Redisson 3.x 的客户端入口。
    // 这里直接使用 spring.redis.cluster.nodes，避免再维护一份 Redis 地址。
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(RedisProperties redisProperties) {
        Config config = new Config();

        RedisProperties.Cluster cluster = redisProperties.getCluster();
        if (cluster != null && cluster.getNodes() != null && !cluster.getNodes().isEmpty()) {
            List<String> nodes = cluster.getNodes().stream()
                    .map(node -> "redis://" + node)
                    .collect(Collectors.toList());
            // 【新增】useClusterServers：Redisson 集群模式配置。
            ClusterServersConfig clusterConfig = config.useClusterServers()
                    .addNodeAddress(nodes.toArray(new String[0]));
            if (redisProperties.getPassword() != null) {
                clusterConfig.setPassword(redisProperties.getPassword());
            }
        } else {
            // 【新增】useSingleServer：单机 Redis 模式，供本地没有集群时使用。
            config.useSingleServer()
                    .setAddress("redis://" + redisProperties.getHost() + ":" + redisProperties.getPort())
                    .setPassword(redisProperties.getPassword());
        }
        return Redisson.create(config);
    }
}
