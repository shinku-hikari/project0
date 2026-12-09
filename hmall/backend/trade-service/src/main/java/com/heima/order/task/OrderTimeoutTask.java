package com.heima.order.task;

import com.heima.order.domain.po.Order;
import com.heima.order.enums.OrderStatus;
import com.heima.order.service.IOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单超时关闭任务：定时扫描超过支付时限的未付款订单并关闭。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderTimeoutTask {

    private final IOrderService orderService;

    /**
     * 支付超时时长（分钟）。
     */
    @Value("${hm.order.timeout-minutes:30}")
    private long timeoutMinutes;

    /**
     * 只扫描最近多少小时内创建的订单，避免首次启动时把历史订单全部关闭。
     */
    @Value("${hm.order.timeout-lookback-hours:24}")
    private long lookbackHours;

    /**
     * 单次最多处理的订单数。
     */
    @Value("${hm.order.timeout-batch-size:100}")
    private int batchSize;

    // 【新增】@Scheduled：Spring 定时任务注解。
    // fixedDelayString 表示“上一次执行结束后再等待指定毫秒”，任务执行时间过长时不会重叠执行。
    @Scheduled(fixedDelayString = "${hm.order.timeout-scan-interval-ms:60000}")
    public void closeTimeoutOrders() {
        LocalDateTime now = LocalDateTime.now();
        //减去分钟数
        LocalDateTime deadline = now.minusMinutes(timeoutMinutes);
        //减去小时数
        LocalDateTime earliest = now.minusHours(lookbackHours);

        // 【新增】.last("LIMIT ...")：MyBatis-Plus 在 SQL 末尾追加片段，用来限制单批处理数量。
        List<Order> orders = orderService.lambdaQuery()
                .eq(Order::getStatus, OrderStatus.UNPAID.getCode())
                .ge(Order::getCreateTime, earliest)
                .lt(Order::getCreateTime, deadline)
                .last("LIMIT " + batchSize)
                .list();

        if (orders.isEmpty()) {
            return;
        }

        log.info("发现超时未支付订单 {} 条，开始关闭", orders.size());
        for (Order order : orders) {
            try {
                // 【新增】关闭订单内部使用条件更新，只有“未付款 -> 关闭”成功才返还库存。
                // 多实例同时扫描时，重复调用不会重复返还库存。
                boolean closed = orderService.cancelOrder(order.getId());
                log.info("订单 {} 关闭结果：{}", order.getId(), closed);
            } catch (Exception e) {
                // 单笔失败不影响其他订单，下一轮扫描会继续重试。
                log.error("关闭超时订单失败：{}", order.getId(), e);
            }
        }
    }
}
