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
 * 秒杀订单消费者:从 Redis Stream 读取订单消息并落库。
 *
 * <p>消费分两个阶段(Redis 官方推荐的两阶段模式):
 * <ol>
 *     <li>阶段一:用 ID {@code 0} 反复读取,把自己的 PEL(Pending Entries List,
 *         已投递但未 ACK 的消息)处理干净 —— 覆盖消费者崩溃后遗留的消息;</li>
 *     <li>阶段二:切换成 ID {@code >} 读取新消息,配合 block 阻塞等待。</li>
 * </ol>
 *
 * <p><b>注意</b>:ID {@code >} 表示"只要从没投递过的消息",其余任何 ID(含 {@code 0})
 * 读的都是本消费者的 PEL。所以两阶段缺一不可 —— 只用 {@code 0} 会永远读不到新消息,
 * 只用 {@code >} 则崩溃前的消息会永久遗留在 PEL 里没人管。
 *
 * <p>失败处理:业务性拒绝(库存不足、重复下单)属确定性失败,重试无意义,直接 ACK;
 * 系统异常则不予 ACK,留给下一轮重试,投递次数达到 {@code SECKILL_MAX_DELIVERY}
 * 后转入死信队列,避免一条坏消息把队列堵死。
 *
 * <p>★ [2026-10-15] 本类为解决「主循环读不到新消息」与「pending 处理死循环」两个缺陷而新增,
 * 详见项目根目录 CHANGELOG.md。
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

    /** 停机标志,@PreDestroy 时置为 false,让消费线程自行退出 */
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

    private void consume() {
        drainPending();
        readNewMessages();
    }

    /**
     * 阶段一:处理本消费者 PEL 中遗留的消息。
     * 这里 ID 传 {@code 0} 是<b>正确</b>用法 —— 目标就是读 pending。
     *
     * <p>★ [2026-10-15] 修复点:读到空即正常 return。
     * 旧写法是先 {@code list.get(0)} 再判 null,空队列时先抛 IndexOutOfBounds 被 catch 吞掉,
     * 配合外层 {@code while(true)} 形成死循环。
     */
    private void drainPending() {
        while (running) {
            try {
                List<MapRecord<String, Object, Object>> records = read(ReadOffset.from("0"), 10, false);
                if (records.isEmpty()) {
                    return; // 读空了说明 PEL 已清干净,正常退出(旧实现在这里 list.get(0) 抛异常导致死循环)
                }
                records.forEach(this::process);
            } catch (Exception e) {
                log.error("处理 PEL 遗留消息异常,稍后重试", e);
                sleepQuietly(1000);
            }
        }
    }

    /**
     * 阶段二:用 {@code >} 阻塞等待新消息。
     *
     * <p>★ [2026-10-15] 修复点:必须用 {@link ReadOffset#lastConsumed()}(即 ID {@code >})。
     * 旧实现主循环用的是 {@code from("0")},读的是自己的 PEL,新消息永远不会被投递。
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
     * @param offset 读取位置:新消息用 {@link ReadOffset#lastConsumed()}(即 {@code >}),
     *               PEL 用 {@link ReadOffset#from(String)}
     * @param block  是否阻塞等待;注意 Redis 对非 {@code >} 的 ID 会忽略 BLOCK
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

    private void process(MapRecord<String, Object, Object> record) {
        VoucherOrder order = BeanUtil.fillBeanWithMap(record.getValue(), new VoucherOrder(), true);
        try {
            Result result = voucherOrderService.createVoucherOrder(order);
            if (result != null && Boolean.TRUE.equals(result.getSuccess())) {
                acknowledge(record);
                return;
            }
            // 业务拒绝是确定性结果(例如库存已被扣完、该用户已下过单),重试多少次都一样,直接确认掉
            log.warn("订单被业务拒绝,不再重试: orderId={}, reason={}",
                    order.getId(), result == null ? "返回值为空" : result.getErrorMsg());
            acknowledge(record);
        } catch (Exception e) {
            // 系统异常(数据库不可用等)可能恢复,先不 ACK,留给下一轮重试
            log.error("处理秒杀订单异常: orderId={}, messageId={}", order.getId(), record.getId(), e);
            if (deliveryCount(record.getId()) >= SECKILL_MAX_DELIVERY) {
                moveToDeadLetterQueue(record, e);
                acknowledge(record);
            }
        }
    }

    /** 查询该消息已被投递的次数,用于判断是否该放弃重试。 */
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

    /** ★ [2026-10-15] 新增:把彻底处理不了的消息转存到死信队列,避免坏消息无限重试堵死队列。 */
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
