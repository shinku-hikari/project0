package com.hmdp.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 秒杀并发正确性测试:验证高并发下不超卖、不重复下单、Redis 库存与数据库订单数一致。
 *
 * <p>依赖真实的 Redis 与 MySQL(读 application.yaml 配置)。使用专用 voucherId,
 * 用例前后各自清理,不污染业务数据。
 */
@SpringBootTest
class SeckillConcurrencyTest {

    /** 库存量 */
    private static final int STOCK = 100;
    /** 并发用户数,刻意远大于库存以制造竞争 */
    private static final int USERS = 300;
    /** 专用测试券 ID,与业务数据隔离 */
    private static final long VOUCHER_ID = 999000001L;
    private static final long USER_ID_BASE = 900000000L;

    private static final String STOCK_KEY = "seckill:stock:" + VOUCHER_ID;
    private static final String ORDER_KEY = "seckill:order:" + VOUCHER_ID;

    @Resource
    private IVoucherOrderService voucherOrderService;
    @Resource
    private ISeckillVoucherService seckillVoucherService;
    // 这里必须用 @Autowired 按类型注入:容器里另有一个同名但类型为 RedisTemplate 的 bean,
    // 用 @Resource 会先按字段名命中它,导致类型不符
    @Autowired
    private StringRedisTemplate redisTemplate;

    @BeforeEach
    void setUp() {
        cleanUp();
        SeckillVoucher voucher = new SeckillVoucher();
        voucher.setVoucherId(VOUCHER_ID);
        voucher.setStock(STOCK);
        voucher.setBeginTime(LocalDateTime.now().minusDays(1));
        voucher.setEndTime(LocalDateTime.now().plusDays(1));
        seckillVoucherService.save(voucher);
        // 秒杀脚本以 Redis 中的库存为准,所以这里做一次预热
        redisTemplate.opsForValue().set(STOCK_KEY, String.valueOf(STOCK));
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    /** 清理本次测试产生的券、订单与 Redis 键。 */
    private void cleanUp() {
        voucherOrderService.remove(new QueryWrapper<VoucherOrder>().eq("voucher_id", VOUCHER_ID));
        seckillVoucherService.remove(new QueryWrapper<SeckillVoucher>().eq("voucher_id", VOUCHER_ID));
        redisTemplate.delete(STOCK_KEY);
        redisTemplate.delete(ORDER_KEY);
    }

    @Test
    @DisplayName("300 用户抢 100 库存:不超卖、不重复下单、库存归零")
    void shouldNotOversellUnderConcurrency() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(USERS);
        CountDownLatch ready = new CountDownLatch(USERS);
        CountDownLatch fire = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(USERS);
        AtomicInteger accepted = new AtomicInteger();

        for (int i = 0; i < USERS; i++) {
            long userId = USER_ID_BASE + i;
            pool.submit(() -> {
                try {
                    UserDTO user = new UserDTO();
                    user.setId(userId);
                    UserHolder.saveUser(user);
                    ready.countDown();
                    fire.await();  // 所有线程就位后统一发令,制造真实竞争
                    Result result = voucherOrderService.seckillVoucher(VOUCHER_ID);
                    if (result != null && Boolean.TRUE.equals(result.getSuccess())) {
                        accepted.incrementAndGet();
                    }
                } catch (Exception ignored) {
                    // 抢不到或抛异常都归为失败,不影响断言
                } finally {
                    UserHolder.removeUser();
                    done.countDown();
                }
            });
        }

        assertTrue(ready.await(30, TimeUnit.SECONDS), "并发线程未全部就绪");
        long startAt = System.currentTimeMillis();
        fire.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "并发请求未在 60 秒内完成");
        long cost = System.currentTimeMillis() - startAt;
        pool.shutdownNow();

        // 订单是异步落库的,轮询等消费者追上
        long orderCount = waitForOrders(30_000);

        System.out.printf("%n[压测结果] %d 用户抢 %d 库存 → 接口成功 %d 单,耗时 %d ms,最终落库 %d 单%n",
                USERS, STOCK, accepted.get(), cost, orderCount);

        assertEquals(STOCK, accepted.get(), "接口放行的人数应恰好等于库存,多了就是超卖");
        assertEquals(STOCK, orderCount, "数据库订单数应等于库存,多了就是超卖");
        assertEquals("0", redisTemplate.opsForValue().get(STOCK_KEY), "Redis 库存应被扣到 0");

        List<VoucherOrder> orders = voucherOrderService.list(
                new QueryWrapper<VoucherOrder>().eq("voucher_id", VOUCHER_ID));
        Set<Long> userIds = new HashSet<>();
        for (VoucherOrder order : orders) {
            assertTrue(userIds.add(order.getUserId()), "存在同一用户重复下单: " + order.getUserId());
        }
    }

    /**
     * 轮询等待异步消费者把订单落库。
     *
     * @return 超时前观测到的订单数
     */
    private long waitForOrders(long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        long count = 0;
        while (System.currentTimeMillis() < deadline) {
            count = voucherOrderService.count(
                    new QueryWrapper<VoucherOrder>().eq("voucher_id", VOUCHER_ID));
            if (count >= STOCK) {
                return count;
            }
            Thread.sleep(300);
        }
        return count;
    }
}
