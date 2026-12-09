package com.hmdp.service;

import cn.hutool.json.JSONUtil;
import com.hmdp.cache.CacheInvalidationPublisher;
import com.hmdp.cache.LocalCacheEntry;
import com.hmdp.cache.LocalCacheManager;
import com.hmdp.dto.Result;
import com.hmdp.entity.RedisData;
import com.hmdp.entity.Shop;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static com.hmdp.Constant.RedisConstant.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 多级缓存端到端验证:回源写入、L1 拦截、广播失效、逻辑过期重建、空值缓存。
 *
 * <p>依赖真实的 Redis 与 MySQL(读 application.yaml 配置)。用例自建自删一条店铺数据,
 * 不污染业务数据。
 */
@SpringBootTest
class ShopCacheConsistencyTest {

    @Autowired
    private IShopService shopService;
    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private LocalCacheManager localCacheManager;
    @Autowired
    private CacheInvalidationPublisher cacheInvalidationPublisher;

    private static final String SHOP_NAME = "多级缓存测试店铺";
    private static final String UPDATED_NAME = "改过名字的店铺";

    private Long shopId;
    private String cacheKey;

    @BeforeEach
    void setUp() {
        Shop shop = new Shop();
        shop.setName(SHOP_NAME);
        shop.setTypeId(1L);
        shop.setImages("");
        shop.setArea("测试商圈");
        shop.setAddress("测试地址 1 号");
        shop.setX(121.47);
        shop.setY(31.23);
        shop.setAvgPrice(50L);
        shop.setSold(0);
        shop.setComments(0);
        shop.setScore(45);
        shop.setOpenHours("09:00-21:00");
        shopService.save(shop);

        shopId = shop.getId();
        cacheKey = CACHE_SHOP_LOGIC_KEY + shopId;
    }

    @AfterEach
    void tearDown() {
        if (shopId != null) {
            shopService.removeById(shopId);
            redisTemplate.delete(cacheKey);
            redisTemplate.delete(CACHE_EMPTY_KEY + shopId);
            redisTemplate.delete(LOCK_SHOP_KEY + shopId);
            localCacheManager.invalidate(cacheKey);
        }
    }

    @Test
    @DisplayName("首次查询回源 MySQL,并把结果同时写入 L1 与 L2")
    void shouldLoadFromDbAndFillBothLevels() {
        Result result = shopService.queryById(shopId);

        assertTrue(result.getSuccess(), "查询应成功");
        assertEquals(SHOP_NAME, ((Shop) result.getData()).getName());

        assertNotNull(localCacheManager.get(cacheKey), "L1 未被回填");
        String l2 = redisTemplate.opsForValue().get(cacheKey);
        assertNotNull(l2, "L2 未被写入");

        // L2 里存的应是 RedisData 的 JSON,而不是店铺字段平铺
        RedisData redisData = JSONUtil.toBean(l2, RedisData.class);
        assertNotNull(redisData.getData(), "L2 中 RedisData.data 为空");
        assertNotNull(redisData.getExpireTime(), "L2 中未写入逻辑过期时间");
    }

    @Test
    @DisplayName("第二次查询由 L1 命中:删掉 L2 后仍能查到")
    void shouldHitLocalCacheOnSecondQuery() {
        shopService.queryById(shopId);
        // 把 L2 删掉。若第二次仍查得到,数据只可能来自 L1
        redisTemplate.delete(cacheKey);

        LocalCacheEntry<Shop> entry = localCacheManager.get(cacheKey);
        assertNotNull(entry, "前置条件:L1 应已有数据");

        Result result = shopService.queryById(shopId);

        assertTrue(result.getSuccess(), "L2 已删,仍应能从 L1 命中");
        assertEquals(SHOP_NAME, ((Shop) result.getData()).getName());
    }

    @Test
    @DisplayName("广播失效消息后,本实例的 L1 被清掉")
    void shouldEvictLocalCacheOnBroadcast() throws Exception {
        shopService.queryById(shopId);
        assertNotNull(localCacheManager.get(cacheKey), "前置条件:L1 应有数据");

        cacheInvalidationPublisher.publish(cacheKey);

        assertL1Cleared(cacheKey, 5000);
    }

    @Test
    @DisplayName("更新店铺后缓存失效,再查到的是新值")
    void shouldSeeUpdatedValueAfterUpdate() throws Exception {
        Result first = shopService.queryById(shopId);
        assertEquals(SHOP_NAME, ((Shop) first.getData()).getName());

        Shop update = new Shop();
        update.setId(shopId);
        update.setName(UPDATED_NAME);
        shopService.updateShopById(update);

        assertL1Cleared(cacheKey, 5000);
        assertNull(redisTemplate.opsForValue().get(cacheKey), "更新后 L2 未被删除");

        Result second = shopService.queryById(shopId);
        assertEquals(UPDATED_NAME, ((Shop) second.getData()).getName(),
                "更新后仍读到旧值,缓存未失效");
    }

    @Test
    @DisplayName("L2 逻辑过期后:立即返回旧值,并在后台把缓存重建为新值")
    void shouldReturnStaleValueAndRebuildInBackground() throws Exception {
        // 人为写一条「已逻辑过期」的缓存,里面是旧名字
        Shop staleShop = new Shop();
        staleShop.setId(shopId);
        staleShop.setName("过期的旧名字");
        RedisData stale = new RedisData();
        stale.setData(JSONUtil.toJsonStr(staleShop));
        stale.setExpireTime(LocalDateTime.now().minusSeconds(1));
        redisTemplate.opsForValue().set(cacheKey, JSONUtil.toJsonStr(stale));
        localCacheManager.invalidate(cacheKey);

        Result result = shopService.queryById(shopId);

        // 关键:逻辑过期不阻塞请求,当场返回的是旧数据
        assertEquals("过期的旧名字", ((Shop) result.getData()).getName(),
                "逻辑过期时应立即返回旧值,而不是等待重建");

        // 后台线程应把 L2 刷成数据库里的真实数据
        awaitNotNull(() -> {
            String json = redisTemplate.opsForValue().get(cacheKey);
            if (json == null) {
                return null;
            }
            Shop cached = JSONUtil.toBean(JSONUtil.toBean(json, RedisData.class).getData(), Shop.class);
            return SHOP_NAME.equals(cached.getName()) ? cached : null;
        }, 5000, "后台重建未把 L2 刷新为数据库中的新值");
    }

    @Test
    @DisplayName("查询不存在的店铺:写空值缓存,且 TTL 落在空值 key 上")
    void shouldCacheNullForMissingShop() {
        long missingId = shopId + 100000L;
        String emptyKey = CACHE_EMPTY_KEY + missingId;
        redisTemplate.delete(emptyKey);

        Result result = shopService.queryById(missingId);

        assertFalse(result.getSuccess(), "不存在的店铺应返回失败");
        assertTrue(redisTemplate.hasKey(emptyKey), "未写入空值缓存,无法防穿透");

        Long ttl = redisTemplate.getExpire(emptyKey, TimeUnit.SECONDS);
        assertNotNull(ttl, "空值缓存读不到 TTL");
        assertTrue(ttl > 0 && ttl <= SHOP_NULL_TTL_SECONDS,
                "空值缓存的 TTL 应设在 cache:empty:{id} 上,实际 TTL=" + ttl);

        redisTemplate.delete(emptyKey);
    }

    // ==================== 辅助方法 ====================

    /** 轮询等待 L1 中该 key 被清掉。 */
    private void assertL1Cleared(String key, long timeoutMillis) throws InterruptedException {
        awaitCondition(() -> localCacheManager.get(key) == null, timeoutMillis,
                () -> "L1 中的 " + key + " 未被清理");
    }

    private void awaitNotNull(Supplier<?> probe, long timeoutMillis, String message)
            throws InterruptedException {
        awaitCondition(() -> probe.get() != null, timeoutMillis, () -> message);
    }

    /**
     * 轮询等条件成立。广播的接收是异步的(监听容器在自己的线程里回调),
     * 所以不能 publish 完立刻断言,要给一点传播时间。
     */
    private void awaitCondition(Supplier<Boolean> condition, long timeoutMillis,
                                Supplier<String> message) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.get())) {
                return;
            }
            Thread.sleep(50);
        }
        fail(message.get());
    }
}
