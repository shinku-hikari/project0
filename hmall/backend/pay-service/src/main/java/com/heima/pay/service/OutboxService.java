package com.heima.pay.service;

import com.heima.common.metrics.BusinessMetrics;
import com.heima.pay.domain.po.PayOutbox;
import com.heima.pay.enums.OutboxStatus;
import com.heima.pay.mapper.PayOutboxMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 支付成功事件 Outbox 服务：负责事件落库、可靠发送、失败退避重试。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxService {

    private final PayOutboxMapper outboxMapper;
    private final RabbitTemplate rabbitTemplate;
    private final BusinessMetrics businessMetrics;

    @Value("${hm.outbox.batch-size:50}")
    private int batchSize;

    @Value("${hm.outbox.max-retry:10}")
    private int maxRetry;

    @Value("${hm.outbox.confirm-timeout-ms:3000}")
    private long confirmTimeoutMs;

    @Value("${hm.outbox.sending-timeout-seconds:60}")
    private int sendingTimeoutSeconds;

    /**
     * 在支付本地事务中写入一条“支付成功”事件。
     */
    @Transactional
    public void savePaySuccessEvent(Long bizOrderNo) {
        PayOutbox message = new PayOutbox();
        // 【新增】UUID：为每条事件生成稳定的消息 id，重试时不变，消费端据此幂等。
        message.setMessageId(UUID.randomUUID().toString().replace("-", ""));
        // 沿用现有交换机/路由键，避免一次性迁移现有队列。
        message.setExchange("pay.status.queue");
        message.setRoutingKey("pay.success");
        message.setPayload(String.valueOf(bizOrderNo));
        message.setStatus(OutboxStatus.PENDING.getCode());
        message.setRetryCount(0);
        message.setNextRetryTime(LocalDateTime.now());
        outboxMapper.insert(message);
        log.info("支付成功事件已写入 Outbox，messageId={}, orderId={}", message.getMessageId(), bizOrderNo);
    }

    /**
     * 扫描并发送待处理事件。
     */
    @Transactional
    public void relayPendingMessages() {
        // 先恢复因进程崩溃卡在 SENDING 的消息。
        outboxMapper.resetStaleSending(sendingTimeoutSeconds);

        List<PayOutbox> messages = outboxMapper.selectPendingForUpdate(
                OutboxStatus.PENDING.getCode(), batchSize);
        if (messages.isEmpty()) {
            return;
        }

        for (PayOutbox message : messages) {
            message.setStatus(OutboxStatus.SENDING.getCode());
            outboxMapper.updateById(message);

            try {
                sendWithConfirm(message);
                message.setStatus(OutboxStatus.SENT.getCode());
                message.setLastError(null);
                outboxMapper.updateById(message);
                // 【新增】Outbox 发送成功指标。
                businessMetrics.outboxSent();
                log.info("Outbox 消息发送成功，messageId={}", message.getMessageId());
            } catch (Exception e) {
                handleSendFailure(message, e);
            }
        }
    }

    /**
     * 发送消息并等待 RabbitMQ 发布确认。
     */
    private void sendWithConfirm(PayOutbox message) throws Exception {
        // 【新增】CorrelationData：携带消息 id，RabbitMQ 的确认结果会回填到它的 future 中。
        CorrelationData correlationData = new CorrelationData(message.getMessageId());

        // 【新增】MessagePostProcessor：发送前修改消息属性。
        // 把 Outbox 的 messageId 写入 AMQP 消息属性，消费端用 @Header(AmqpHeaders.MESSAGE_ID) 读取。
        rabbitTemplate.convertAndSend(
                message.getExchange(),
                message.getRoutingKey(),
                // 【新增】payload 在 Outbox 中按字符串存储，发送时转回 Long，
                // 保持与原有消费者 handlePayStatus(Long orderId) 的消息格式兼容。
                Long.valueOf(message.getPayload()),
                m -> {
                    m.getMessageProperties().setMessageId(message.getMessageId());
                    return m;
                },
                correlationData
        );

        // 【新增】CorrelationData#getFuture()：等待 broker 的 ack/nack。
        // 超时会抛 TimeoutException，交给上层按失败重试处理。
        CorrelationData.Confirm confirm = correlationData.getFuture()
                .get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
        if (!confirm.isAck()) {
            throw new IllegalStateException("RabbitMQ 未确认消息：" + confirm.getReason());
        }
    }

    /**
     * 处理发送失败：退避重试，达到上限后标记 FAILED。
     */
    private void handleSendFailure(PayOutbox message, Exception e) {
        int retry = message.getRetryCount() == null ? 1 : message.getRetryCount() + 1;
        message.setRetryCount(retry);
        message.setLastError(truncate(e.getMessage(), 500));

        if (retry >= maxRetry) {
            message.setStatus(OutboxStatus.FAILED.getCode());
            // 【新增】Outbox 最终失败指标，用于告警。
            businessMetrics.outboxFailed();
            log.error("Outbox 消息达到最大重试次数，messageId={}", message.getMessageId(), e);
        } else {
            long delay = backoffSeconds(retry);
            message.setStatus(OutboxStatus.PENDING.getCode());
            message.setNextRetryTime(LocalDateTime.now().plusSeconds(delay));
            log.warn("Outbox 消息发送失败，{} 秒后重试，messageId={}", delay, message.getMessageId(), e);
        }
        outboxMapper.updateById(message);
    }

    /**
     * 指数退避：5、10、20、40……最大 300 秒。
     */
    private long backoffSeconds(int retry) {
        // 【新增】位运算计算 2 的幂，避免循环和 Math.pow 的浮点误差。
        long seconds = 5L * (1L << Math.min(retry, 6));
        return Math.min(seconds, 300);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
