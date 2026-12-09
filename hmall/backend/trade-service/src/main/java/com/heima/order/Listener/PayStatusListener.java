package com.heima.order.Listener;

import cn.hutool.core.util.StrUtil;
import com.heima.common.metrics.BusinessMetrics;
import com.heima.order.service.IOrderService;
import com.heima.order.service.MqIdempotentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

/**
 * 支付状态监听器：消费支付成功消息并更新订单状态。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayStatusListener {

    private final IOrderService orderService;
    private final MqIdempotentService idempotentService;
    private final BusinessMetrics businessMetrics;

    // 监听支付信息,标记订单为已支付
    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(value = "pay.status.queue111", durable = "true"),
            exchange = @Exchange(value = "pay.status.queue", type = ExchangeTypes.TOPIC),
            key = "pay.success"
//            arguments = @Argument(name = "x-delayed-type", value = "lazy")//设置为lazy模式让消息先进磁盘再读取 mq容器中没有延迟消息组件,暂时不启用
    ))
    // 【新增】@Transactional：把“写消费记录”和“更新订单状态”放在同一个本地事务中。
    // 业务失败时消费记录一起回滚，消息重投后还能再次处理。
    @Transactional
    public void handlePayStatus(Message message,
                                // 【新增】@Header(AmqpHeaders.MESSAGE_ID)：从消息属性中读取 messageId。
                                // 生产者 Outbox 会把这个 id 写进 AMQP 属性，重试时保持不变。
                                @Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId) {
        // 【修改】原方法直接声明 Long orderId，Spring 会把任意字节数组按首字节强转，
        // 例如 "not-a-number" 会被转成 110，从而绕过校验。
        // 这里显式读取消息体并严格解析，非法消息抛异常进入重试/错误队列。
        String body = new String(message.getBody(), StandardCharsets.UTF_8).trim();
        if (body.startsWith("\"") && body.endsWith("\"")) {
            body = body.substring(1, body.length() - 1);
        }
        Long orderId;
        try {
            orderId = Long.valueOf(body);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("非法支付消息，无法解析订单号：" + body, e);
        }

        // 兼容旧消息：没有 messageId 时用业务键兜底，保证同一条旧消息也不会重复处理。
        String msgId = StrUtil.blankToDefault(messageId, "PAY_SUCCESS:" + orderId);

        if (!idempotentService.tryConsume("trade-pay-status", msgId, String.valueOf(orderId))) {
            // 【新增】重复消息指标，result=duplicate。
            businessMetrics.mqConsumed("pay.status.queue111", "duplicate");
            return;
        }

        boolean changed = orderService.markOrderPaySuccess(orderId);
        // 【新增】消费成功指标，可按 result 区分 success/duplicate。
        businessMetrics.mqConsumed("pay.status.queue111", "success");
        log.info("支付成功消息处理完成，orderId={}, changed={}", orderId, changed);
    }
}
