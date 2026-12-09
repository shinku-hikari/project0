package com.heima.order.Listener;

import com.heima.order.config.ErrorQueueConfig;
import com.heima.order.service.MqErrorLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 错误消息监听器：消费错误队列并把失败消息落库。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ErrorListener {

    private final MqErrorLogService errorLogService;

    /**
     * 处理进入错误队列的消息。
     */
    // 【新增】@RabbitListener(queues = ...)：监听指定队列。
    // 原实现整个监听器被注释，错误消息进入队列后无人消费。
    @RabbitListener(queues = ErrorQueueConfig.ERROR_QUEUE)
    public void handleError(Message message) {
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        String messageId = message.getMessageProperties().getMessageId();
        Object error = message.getMessageProperties().getHeaders().get("x-exception-message");

        errorLogService.saveError("trade-service", messageId, payload,
                error == null ? null : error.toString());
        log.error("消息处理失败，已写入 mq_error_log，messageId={}, error={}", messageId, error);
    }
}
