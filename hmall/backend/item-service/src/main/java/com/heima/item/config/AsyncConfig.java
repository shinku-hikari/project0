package com.heima.item.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * 异步线程池配置：用于商品索引同步，避免阻塞库存事务。
 */
@Configuration
public class AsyncConfig {

    /**
     * 商品索引同步线程池。
     */
    // 【新增】ThreadPoolTaskExecutor：Spring 提供的线程池实现。
    // 队列满时由 AbortPolicy 拒绝，由调用方捕获，不影响库存事务。
    @Bean("itemIndexExecutor")
    public Executor itemIndexExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("item-index-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
