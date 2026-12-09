package com.heima.pay.health;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.heima.pay.domain.po.PayOutbox;
import com.heima.pay.mapper.PayOutboxMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

/**
 * Outbox 健康检查：积压过多时把服务标记为 DOWN，触发告警。
 */
@Component
@RequiredArgsConstructor
public class OutboxHealthIndicator implements HealthIndicator {

    private final PayOutboxMapper outboxMapper;
    private final MeterRegistry meterRegistry;

    @Value("${hm.outbox.health-threshold:100}")
    private long pendingThreshold;

    /**
     * 注册 Outbox 积压量指标。
     */
    // 【新增】@PostConstruct：Bean 初始化后注册 Gauge。
    // Gauge 每次被 Prometheus 抓取时执行回调，实时读取数据库中的积压数量。
    @PostConstruct
    public void registerPendingGauge() {
        // 【新增】Gauge.builder：注册可观测的瞬时值指标。
        Gauge.builder("hmall.outbox.pending", outboxMapper, mapper -> {
                    Long pending = mapper.selectCount(
                            new QueryWrapper<PayOutbox>().in("status", 0, 3));
                    return pending == null ? 0 : pending.doubleValue();
                })
                .description("待发送和发送中的 Outbox 消息数")
                .register(meterRegistry);
    }

    /**
     * 统计待发送和发送中的消息数量。
     */
    // 【新增】HealthIndicator：Spring Boot Actuator 健康检查扩展点。
    // /actuator/health 会调用 health()，返回值会出现在健康详情中。
    @Override
    public Health health() {
        Long pending = outboxMapper.selectCount(
                new QueryWrapper<PayOutbox>().in("status", 0, 3));
        long count = pending == null ? 0 : pending;
        if (count > pendingThreshold) {
            // 【新增】Health.down()：健康状态变为 DOWN，Prometheus/Alertmanager 可据此告警。
            return Health.down()
                    .withDetail("pending", count)
                    .withDetail("threshold", pendingThreshold)
                    .build();
        }
        return Health.up()
                .withDetail("pending", count)
                .withDetail("threshold", pendingThreshold)
                .build();
    }
}
