package com.heima.common.config;

import com.heima.common.metrics.BusinessMetrics;
import io.micrometer.core.aop.TimedAspect;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 观测自动装配：注册 @Timed 切面和业务指标集合。
 */
@Configuration
@ConditionalOnClass({MeterRegistry.class, TimedAspect.class})
public class ObservabilityConfig {

    /**
     * 让 @Timed 注解生效。
     */
    @Bean
    @ConditionalOnMissingBean
    public TimedAspect timedAspect(MeterRegistry registry) {
        return new TimedAspect(registry);
    }

    /**
     * 注册业务指标集合。
     */
    @Bean
    @ConditionalOnMissingBean
    public BusinessMetrics businessMetrics(MeterRegistry registry,
                                           @Value("${spring.application.name:unknown}") String applicationName) {
        // 【新增】commonTags：给该服务所有指标统一加上 application 标签，
        // Prometheus/Grafana 里可以按服务筛选。
        registry.config().commonTags("application", applicationName);
        return new BusinessMetrics(registry);
    }
}
