package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.service.IVoucherOrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.hmdp.Constant.RedisConstant.SECKILL_MAX_DELIVERY;
import static com.hmdp.Constant.RedisConstant.SECKILL_ORDER_CONSUMER;
import static com.hmdp.Constant.RedisConstant.SECKILL_ORDER_DLQ;
import static com.hmdp.Constant.RedisConstant.SECKILL_ORDER_GROUP;
import static com.hmdp.Constant.RedisConstant.SECKILL_ORDER_STREAM;

/**
 * 秒杀订单消费者:异步读取 Redis Stream 中的订单消息并落库,为秒杀接口削峰。
 *
 * <p>消费分两阶段:先用 ID 0 清空自己的 PEL(处理上次崩溃遗留的消息),再用 ID &gt; 读取新消息。
 * 业务性拒绝直接确认,系统异常重试至上限后转入死信队列。
 */
@Slf4j
@Component
public class SeckillOrderConsumer {

    private final StringRedisTemplate redisTemplate;
    private final IVoucherOrderService voucherOrderService;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "seckill-order-consumer");
        thread.setDaemon(true);
        return thread;
    });

    /** 停机标志,置为 false 后消费线程跑完当前一轮就退出 */
    private volatile boolean running = true;

    public SeckillOrderConsumer(StringRedisTemplate redisTemplate, IVoucherOrderService voucherOrderService) {
        this.redisTemplate = redisTemplate;
        this.voucherOrderService = voucherOrderService;
    }

    @PostConstruct
    public void start() {
        executor.submit(this::consume);
        log.info("秒杀订单消费者已启动,队列={}", SECKILL_ORDER_STREAM);
    }

    @PreDestroy
    public void stop() {
        running = false;
        executor.shutdown();
        log.info("秒杀订单消费者已停止");
    }

    /** 先清空 PEL,再进入常规消费循环。 */
    private void consume() {
        drainPending();
        readNewMessages();
    }

    /**
     * 阶段一:处理 PEL 中未确认的消息。
     *
     * <p>XREADGROUP 传 ID 0 时读的正是本消费者的 PEL,因此读到空就说明已清干净,可以进入阶段二。
     * ★ [2026-10-15] 修复点:此处必须"读空即返回",不能对空结果取下标。
     */
    private void drainPending() {
        while (running) {
            try {
                List<MapRecord<String, Object, Object>> records = read(ReadOffset.from("0"), 10, false);
                if (records.isEmpty()) {
                    return;
                }
                records.forEach(this::process);
            } catch (Exception e) {
                log.error("处理 PEL 遗留消息异常,稍后重试", e);
                sleepQuietly(1000);
            }
        }
    }

    /**
     * 阶段二:阻塞等待新消息。
     *
     * <p>XREADGROUP 只有传 ID &gt; 才会返回从未投递过的消息,传其他 ID 读的都是自己的 PEL。
     * ★ [2026-10-15] 修复点:主循环必须用 {@link ReadOffset#lastConsumed()}(即 ID &gt;)。
     */
    private void readNewMessages() {
        while (running) {
            try {
                List<MapRecord<String, Object, Object>> records = read(ReadOffset.lastConsumed(), 1, true);
                records.forEach(this::process);
            } catch (Exception e) {
                log.error("读取秒杀订单消息异常", e);
                sleepQuietly(500);
            }
        }
    }

    /**
     * 读取消息。
     *
     * @param offset 读取位置:新消息用 {@link ReadOffset#lastConsumed()}(即 ID {@code >}),
     *               PEL 用 {@link ReadOffset#from(String)}
     * @param block  是否阻塞等待。注意 Redis 对非 {@code >} 的 ID 会忽略 BLOCK
     */
    private List<MapRecord<String, Object, Object>> read(ReadOffset offset, int count, boolean block) {
        StreamReadOptions options = StreamReadOptions.empty().count(count);
        if (block) {
            options = options.block(Duration.ofSeconds(2));
        }
        List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().read(
                Consumer.from(SECKILL_ORDER_GROUP, SECKILL_ORDER_CONSUMER),
                options,
                StreamOffset.create(SECKILL_ORDER_STREAM, offset));
        return records == null ? Collections.emptyList() : records;
    }

    /**
     * 处理单条订单:调业务方法落库,成功后用 XACK 确认。
     *
     * <p>业务性拒绝是确定性结果(库存被扣完、该用户已下过单),重试多少次都一样,直接确认;
     * 系统异常则不予确认,消息留在 PEL 里等下轮重试。
     */
    private void process(MapRecord<String, Object, Object> record) {
        VoucherOrder order = BeanUtil.fillBeanWithMap(record.getValue(), new VoucherOrder(), true);
        try {
            Result result = voucherOrderService.createVoucherOrder(order);
            if (result != null && Boolean.TRUE.equals(result.getSuccess())) {
                acknowledge(record);
                return;
            }
            log.warn("订单被业务拒绝,不再重试: orderId={}, reason={}",
                    order.getId(), result == null ? "返回值为空" : result.getErrorMsg());
            acknowledge(record);
        } catch (Exception e) {
            log.error("处理秒杀订单异常: orderId={}, messageId={}", order.getId(), record.getId(), e);
            if (deliveryCount(record.getId()) >= SECKILL_MAX_DELIVERY) {
                moveToDeadLetterQueue(record, e);
                acknowledge(record);
            }
        }
    }

    /** 用 XPENDING 查该消息已被投递的次数,判断是否该放弃重试。 */
    private long deliveryCount(RecordId recordId) {
        try {
            PendingMessages pending = redisTemplate.opsForStream().pending(
                    SECKILL_ORDER_STREAM,
                    Consumer.from(SECKILL_ORDER_GROUP, SECKILL_ORDER_CONSUMER),
                    Range.unbounded(),
                    100L);
            for (PendingMessage message : pending) {
                if (message.getId().equals(recordId)) {
                    return message.getTotalDeliveryCount();
                }
            }
        } catch (Exception e) {
            log.warn("查询消息投递次数失败: {}", recordId, e);
        }
        return 1L;
    }

    /** 用 XADD 把彻底处理不了的消息转存到死信队列,保留现场便于事后排查。 */
    private void moveToDeadLetterQueue(MapRecord<String, Object, Object> record, Exception cause) {
        try {
            Map<String, Object> data = new HashMap<>();
            record.getValue().forEach((key, value) -> data.put(String.valueOf(key), value));
            data.put("originMessageId", record.getId().getValue());
            data.put("error", cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
            redisTemplate.opsForStream().add(SECKILL_ORDER_DLQ, data);
            log.error("消息重试超限,已转入死信队列: queue={}, originMessageId={}",
                    SECKILL_ORDER_DLQ, record.getId().getValue());
        } catch (Exception e) {
            log.error("转入死信队列失败,消息仍留在 PEL 中: messageId={}", record.getId(), e);
        }
    }

    /** 用 XACK 确认消息,确认后它会从 PEL 中移除,不再被重复投递。 */
    private void acknowledge(MapRecord<String, Object, Object> record) {
        redisTemplate.opsForStream().acknowledge(SECKILL_ORDER_STREAM, SECKILL_ORDER_GROUP, record.getId());
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
