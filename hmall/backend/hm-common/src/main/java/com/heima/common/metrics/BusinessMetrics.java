package com.heima.common.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * 业务指标集合：统一封装计数器，避免业务代码散落指标名和标签。
 */
public class BusinessMetrics {

    private final MeterRegistry registry;

    public BusinessMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void orderCreated() {
        count("hmall.order.created");
    }

    public void orderPaid() {
        count("hmall.order.paid");
    }

    public void orderCancelled() {
        count("hmall.order.cancelled");
    }

    public void paySuccess() {
        count("hmall.pay.success");
    }

    public void payFailed() {
        count("hmall.pay.failed");
    }

    public void outboxSent() {
        count("hmall.outbox.sent");
    }

    public void outboxFailed() {
        count("hmall.outbox.failed");
    }

    public void mqConsumed(String queue, String result) {
        count("hmall.mq.consume", "queue", queue, "result", result);
    }

    public void reconcileDiff(String type) {
        count("hmall.reconcile.diff", "type", type);
    }

    public void cacheL1Hit() {
        count("hmall.cache.l1.hit");
    }

    public void cacheL2Hit() {
        count("hmall.cache.l2.hit");
    }

    public void cacheRebuild() {
        count("hmall.cache.rebuild");
    }

    public void cacheInvalidate() {
        count("hmall.cache.invalidate");
    }

    /**
     * 计数器加一。
     */
    private void count(String name, String... tags) {
        // 【新增】Counter.builder：按指标名 + 标签创建或复用计数器。
        // Micrometer 会按 name + tags 生成唯一 meter，重复调用不会重复注册。
        Counter.builder(name).tags(tags).register(registry).increment();
    }
}
