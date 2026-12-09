package com.heima.pay.task;

import com.heima.pay.service.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Outbox 中继任务：定时把本地消息表中的待发送事件投递到 RabbitMQ。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelayTask {

    private final OutboxService outboxService;

    // 【新增】fixedDelayString：上一次执行结束后再等待指定毫秒，避免任务重叠。
    // 即使 RabbitMQ 短暂不可用，任务下一轮还会继续扫描，不会丢消息。
    @Scheduled(fixedDelayString = "${hm.outbox.relay-interval-ms:5000}")
    public void relay() {
        try {
            outboxService.relayPendingMessages();
        } catch (Exception e) {
            log.error("Outbox 中继任务执行失败", e);
        }
    }
}
