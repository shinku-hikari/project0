package com.heima.order.task;

import com.heima.client.PayClient;
import com.heima.common.metrics.BusinessMetrics;
import com.heima.dto.PayOrderDTO;
import com.heima.enums.PayStatus;
import com.heima.order.domain.po.Order;
import com.heima.order.enums.OrderStatus;
import com.heima.order.service.IOrderService;
import com.heima.order.service.ReconcileDiffService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 对账任务：定时比对订单与支付单，发现并修复不一致数据。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconcileTask {

    private final IOrderService orderService;
    private final PayClient payClient;
    private final ReconcileDiffService reconcileDiffService;
    private final BusinessMetrics businessMetrics;

    @Value("${hm.reconcile.lookback-hours:24}")
    private long lookbackHours;

    @Value("${hm.reconcile.batch-size:200}")
    private int batchSize;

    /**
     * 扫描最近一段时间的订单，和支付单做比对。
     */
    // 【新增】fixedDelayString：上一次对账结束后再等待指定毫秒，避免任务重叠。
    @Scheduled(fixedDelayString = "${hm.reconcile.interval-ms:600000}")
    public void reconcile() {
        LocalDateTime start = LocalDateTime.now().minusHours(lookbackHours);
        List<Order> orders = orderService.lambdaQuery()
                .in(Order::getStatus, OrderStatus.UNPAID.getCode(), OrderStatus.PAID.getCode())
                .ge(Order::getCreateTime, start)
                .last("LIMIT " + batchSize)
                .list();
        if (orders.isEmpty()) {
            return;
        }

        List<Long> orderIds = orders.stream().map(Order::getId).collect(Collectors.toList());
        List<PayOrderDTO> payOrders;
        try {
            // 【新增】批量查询支付单，避免逐单调用 Feign 造成 N+1。
            payOrders = payClient.queryPayOrdersByBizIds(orderIds);
        } catch (Exception e) {
            // 支付服务不可用时跳过本轮，避免把“查询失败”误判成“支付单不存在”。
            log.error("对账查询支付单失败，本轮跳过", e);
            return;
        }

        Map<Long, PayOrderDTO> payMap = payOrders == null
                ? Collections.emptyMap()
                : payOrders.stream().collect(Collectors.toMap(
                        PayOrderDTO::getBizOrderNo, Function.identity(), (a, b) -> a));

        int diffCount = 0;
        for (Order order : orders) {
            PayOrderDTO payOrder = payMap.get(order.getId());
            boolean paySuccess = payOrder != null
                    && PayStatus.TRADE_SUCCESS.equalsValue(payOrder.getStatus());

            if (paySuccess && OrderStatus.UNPAID.equalsValue(order.getStatus())) {
                // 支付成功但订单未更新：自动修复为已支付，并记录差异。
                boolean fixed = orderService.markOrderPaySuccess(order.getId());
                reconcileDiffService.record(order.getId(), "PAID_NOT_MARKED",
                        OrderStatus.PAID.getCode(), order.getStatus(),
                        fixed ? "支付单已成功，订单已自动修复" : "支付单已成功，订单修复失败",
                        fixed);
                // 【新增】按差异类型计数，Grafana 可看 PAID_NOT_MARKED 趋势。
                businessMetrics.reconcileDiff("PAID_NOT_MARKED");
                diffCount++;
            } else if (paySuccess && order.getTotalFee() != null && payOrder.getAmount() != null
                    && !order.getTotalFee().equals(payOrder.getAmount())) {
                reconcileDiffService.record(order.getId(), "AMOUNT_MISMATCH",
                        order.getTotalFee(), payOrder.getAmount(),
                        "订单金额与支付金额不一致", false);
                businessMetrics.reconcileDiff("AMOUNT_MISMATCH");
                diffCount++;
            } else if (!paySuccess && OrderStatus.PAID.equalsValue(order.getStatus())) {
                reconcileDiffService.record(order.getId(), "MARKED_NOT_PAID",
                        order.getStatus(), payOrder == null ? null : payOrder.getStatus(),
                        "订单已支付但支付单未成功", false);
                businessMetrics.reconcileDiff("MARKED_NOT_PAID");
                diffCount++;
            }
        }

        log.info("对账完成，扫描 {} 条订单，发现差异 {} 条", orders.size(), diffCount);
    }
}
