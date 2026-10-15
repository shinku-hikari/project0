package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.cache.CacheInvalidationPublisher;
import com.hmdp.cache.LocalCacheEntry;
import com.hmdp.cache.LocalCacheManager;
import com.hmdp.dto.Result;
import com.hmdp.entity.RedisData;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.cacheclient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.hmdp.Constant.RedisConstant.*;

/**
 * 店铺服务实现。
 *
 * <p>查询走三级:L1 本地 Caffeine → L2 Redis → L3 MySQL,其中 L2 用逻辑过期防止击穿;
 * 修改走「先落库 → 删 L2 → 广播删各实例 L1」,顺序固定,不可颠倒。
 *
 * <p>本文件下半部分保留了两代单级缓存实现(互斥锁、Hash 版逻辑过期),仅作对照,
 * 已不在调用链上,新代码不要参考它们的写法。
 */
@Slf4j
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private LocalCacheManager localCacheManager;
    @Autowired
    private CacheInvalidationPublisher cacheInvalidationPublisher;
    //缓存穿透,缓存空对象 缓存击穿,互斥锁 —— 供下方旧版单级缓存实现使用
    @Autowired
    private cacheclient cacheclient;

    //构建线程池
    private static final ExecutorService Cache_REBUILD_EXECUTOR= Executors.newFixedThreadPool(10);

    // ==================== 多级缓存:对外入口 ====================

    /**
     * 查询店铺:L1 本地缓存 → L2 Redis → L3 MySQL。
     *
     * <p>三道防护:空值缓存防穿透;逻辑过期防击穿(L2 命中但已逻辑过期时仍返回旧值,
     * 由后台线程重建,请求不被阻塞);逻辑过期时长的随机抖动防雪崩。
     *
     * <p>⚠️ 返回的 {@link Shop} 与 L1 中存的是同一个对象引用,调用方务必只读,
     * 不要对它调用 setter,否则会直接污染本地缓存。
     */
    @Override
    public Result queryById(Long id) {
        String key = CACHE_SHOP_LOGIC_KEY + id;

        // 冷启动时多个线程可能同时未命中 L2,抢不到锁的退让重试;限次避免长时间空转
        for (int attempt = 0; attempt < 3; attempt++) {

            // ① L1:进程内缓存,命中即返回,不产生任何网络开销
            LocalCacheEntry<Shop> local = localCacheManager.get(key);
            if (local != null) {
                if (!local.isExpired()) {
                    return Result.ok(local.getValue());
                }
                // L1 已逻辑过期:照样返回旧值,交给后台重建,本线程不等待
                submitRebuild(id, key);
                return Result.ok(local.getValue());
            }

            // ② 防穿透:空值缓存命中,说明查过且确实不存在,直接拒绝,不再落到 MySQL
            if (redisTemplate.hasKey(CACHE_EMPTY_KEY + id)) {
                return Result.fail("店铺不存在");
            }

            // ③ L2:命中后回填 L1
            RedisData redisData = readShopCache(key);
            if (redisData != null) {
                Shop shop = JSONUtil.toBean(redisData.getData(), Shop.class);
                localCacheManager.put(key, new LocalCacheEntry<>(shop, redisData.getExpireTime()));
                if (redisData.getExpireTime().isAfter(LocalDateTime.now())) {
                    return Result.ok(shop);
                }
                submitRebuild(id, key);
                return Result.ok(shop);
            }

            // ④ L2 完全没有(冷启动):抢到锁的线程回源查库,其余等待,避免并发压垮 MySQL
            if (tryLock(id)) {
                try {
                    Shop shop = getById(id);
                    if (shop == null) {
                        redisTemplate.opsForValue().set(CACHE_EMPTY_KEY + id, "");
                        redisTemplate.expire(CACHE_EMPTY_KEY + id, SHOP_NULL_TTL_SECONDS, TimeUnit.SECONDS);
                        return Result.fail("店铺不存在");
                    }
                    LocalDateTime expireTime = writeShopCache(key, shop);
                    localCacheManager.put(key, new LocalCacheEntry<>(shop, expireTime));
                    return Result.ok(shop);
                } finally {
                    unlock(id);
                }
            }
            sleepQuietly(50);   // 没抢到锁,等持锁线程写完缓存再重试
        }
        return Result.fail("系统繁忙,请稍后重试");
    }

    /**
     * 提交后台重建任务。抢到锁才提交,抢不到说明已有线程在重建,直接跳过 ——
     * 逻辑过期方案下本线程已经把旧值返回给调用方了,不需要等重建结果。
     */
    private void submitRebuild(Long id, String key) {
        if (!tryLock(id)) {
            return;
        }
        Cache_REBUILD_EXECUTOR.submit(() -> {
            try {
                rebuildShopCache(id, key);
            } finally {
                unlock(id);
            }
        });
    }

    /**
     * 读取 L2 中的店铺缓存。
     *
     * <p>L2 用 String 存 {@link RedisData} 的 JSON,形如
     * {@code {"data":"{店铺JSON}","expireTime":1792087925000}}。
     * 注意 expireTime 被 Hutool 序列化成了毫秒时间戳,不是可读的日期字符串;
     * 反序列化时按本机时区还原,同一套部署环境下往返一致。
     *
     * <p>之所以用 String 而不是 Hash,是因为 JSON 能自动处理 LocalDateTime 的转换,
     * 不必像 Hash 那样把所有值 toString 存进去、读出来再手工 parse 回来。
     *
     * <p>反序列化失败按未命中处理,让请求走后续流程重新灌一遍缓存,而不是直接抛给用户。
     */
    private RedisData readShopCache(String key) {
        String json = redisTemplate.opsForValue().get(key);
        if (StrUtil.isBlank(json)) {
            return null;
        }
        try {
            return JSONUtil.toBean(json, RedisData.class);
        } catch (Exception e) {
            log.warn("店铺缓存反序列化失败,按未命中处理: key={}", key, e);
            return null;
        }
    }

    /**
     * 写入 L2 店铺缓存,并返回本次写入的逻辑过期时间。
     *
     * <p>逻辑过期时间 = 当前时间 + 固定时长 + 随机抖动,抖动用来打散不同 key 的过期时刻,防雪崩。
     * 同时设一个远长于逻辑过期的物理 TTL 兜底:逻辑过期方案下 key 不会被 Redis 自动删除,
     * 若完全不管,没人再访问的冷数据会永久占用内存。
     */
    private LocalDateTime writeShopCache(String key, Shop shop) {
        RedisData redisData = new RedisData();
        redisData.setData(JSONUtil.toJsonStr(shop));
        LocalDateTime expireTime = LocalDateTime.now()
                .plusSeconds(SHOP_LOGIC_EXPIRE_SECONDS + RandomUtil.randomInt(0, 10));
        redisData.setExpireTime(expireTime);
        redisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData),
                SHOP_CACHE_TTL_HOURS, TimeUnit.HOURS);
        return expireTime;
    }

    /**
     * 后台重建:重新查库,覆盖 L2 与 L1。
     * 查不到说明店铺已被删除,直接清缓存,不再重建。
     */
    private void rebuildShopCache(Long id, String key) {
        Shop shop = getById(id);
        if (shop == null) {
            redisTemplate.delete(key);
            localCacheManager.invalidate(key);
            return;
        }
        LocalDateTime expireTime = writeShopCache(key, shop);
        localCacheManager.put(key, new LocalCacheEntry<>(shop, expireTime));
        log.debug("[多级缓存] 店铺缓存已重建: id={}", id);
    }

    /**
     * 清除店铺缓存:删 L2 + 清本实例 L1 + 广播让其余实例清 L1。
     *
     * <p>调用前必须已经写库。反过来(先清缓存后写库)会出现经典不一致:
     * 清完缓存、库还没更新时,读请求把旧值重新灌回缓存,之后一直读到旧数据。
     *
     * <p>L1 分散在各实例 JVM 内,Redis 删不掉,只能靠广播;发布者自己也会收到这条广播,
     * 这里仍显式清一次,一是幂等无副作用,二是订阅链路万一异常也不至于漏清本地。
     */
    private void evictShopCache(Long id) {
        String key = CACHE_SHOP_LOGIC_KEY + id;
        redisTemplate.delete(key);
        // 旧版互斥锁方案用的 key,过渡期一并清掉,避免存量脏数据
        redisTemplate.delete(CACHE_SHOP_KEY + id);
        localCacheManager.invalidate(key);
        cacheInvalidationPublisher.publish(key);
    }

    /**
     * 获取店铺缓存重建锁。
     *
     * <p>用 SETNX + 超时实现。超时必须设:否则持锁线程一旦异常退出,锁会永久存在,
     * 该店铺的缓存再也无法重建。
     */
    private boolean tryLock(Long id) {
        Boolean flag = redisTemplate.opsForValue()
                .setIfAbsent(LOCK_SHOP_KEY + id, "1", SHOP_LOCK_TTL_SECONDS, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }

    private void unlock(Long id) {
        redisTemplate.delete(LOCK_SHOP_KEY + id);
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public Result updateShopById(Shop shop) {
        if (shop.getId()==null)
            return Result.fail("店铺id不能为空");
        updateById(shop);
        evictShopCache(shop.getId());
        redisTemplate.delete(CACHE_SHOP_LIST_KEY);
        return Result.ok();
    }

    @Override
    public List<Shop> queryShopByType(Integer typeId, Integer current,Double x,Double y) {
        if (x==null||y==null){
            Page<Shop> page =query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            return page.getRecords();
        }
        String S=SHOP_GEO_KEY+typeId;
        int begin=(current-1)*SystemConstants.DEFAULT_PAGE_SIZE;
        int end=current*SystemConstants.DEFAULT_PAGE_SIZE;
        //查询redis,得到符合条件商铺
        GeoResults<RedisGeoCommands.GeoLocation<String>> search = redisTemplate.opsForGeo().search(S,
                GeoReference.fromCoordinate(x, y),
                new Distance(5000),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().
                        includeDistance().limit(end));
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> searchContent = search.getContent().stream()
                .skip(begin).collect(Collectors.toList());
        if (searchContent.isEmpty())
            return null;
        List<Long> ids=new ArrayList<>();
        Map<Long,Double> distances=new HashMap<>();
                searchContent.forEach(result -> {
                    Long shopId = Long.valueOf(result.getContent().getName());
                    ids.add((shopId));
                    distances.put(shopId,result.getDistance().getValue());
                });
                log.debug("shopId:"+distances);
        List<Shop> shops = query().in("id", ids).
                last("ORDER BY FIELD(id," + StrUtil.join(",", ids) + ")")
                .list();
        for (Shop shop : shops)
        {
            shop.setDistance(distances.get(shop.getId()));
        }
        return shops;
    }

    // ==================== 以下为旧版单级缓存实现,保留作对照 ====================

    /** 旧版:Redis 单级 + 逻辑过期,缓存值以 Hash 结构存放。 */
    public Result queryByIdWithLogic(Long id) {
        String s=CACHE_SHOP_LOGIC_KEY+id;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(s);
        if (entries.size()==0){
            return Result.fail("未存入该热点数据");
        }
        RedisData redisData = BeanUtil.fillBeanWithMap(entries, new RedisData(), false);
        LocalDateTime expireTime =LocalDateTime.parse(entries.get("expireTime").toString());
        String data =redisData.getData();
        Shop shop = JSONUtil.toBean(data, Shop.class);
        if (expireTime.isAfter(LocalDateTime.now()))
        {
            return Result.ok(shop);
        }
        else {
            if (lock(""+id))
            {
                Cache_REBUILD_EXECUTOR.submit(() -> {
                    Shop newshop = save2Redis(id,LocalDateTime.now());
                    if (newshop==null)
                        return Result.fail("未载入该热点");
                    unlock(""+id);
                    return Result.ok(newshop);
                });
            }
            return Result.ok(shop);
        }
    }

    /** 旧版:Redis 单级 + 互斥锁,缓存值以 Hash 结构存放。 */
    public Result queryByIdWithLock(Long id) {
        String s2=CACHE_EMPTY_KEY+id;
        //读取缓存
        if (redisTemplate.opsForValue().get(s2)!=null)
        {
            return Result.fail("店铺不存在");
        }
        String s=CACHE_SHOP_KEY+id;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(s);
        if (entries.size()!=0)
        {
            Shop shop = BeanUtil.fillBeanWithMap(entries, new Shop(), false);
            return Result.ok(shop);
        }
        Shop shop;
        if (!lock(s)){
            try {
                Thread.sleep(50);
                return queryByIdWithLock(id);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
        else {
            shop = this.getById(id);
            if (shop==null)
            {
                redisTemplate.opsForValue().set(s2,"");
                redisTemplate.expire(s,3, TimeUnit.MINUTES);
                return Result.fail("店铺不存在");
            }
            //保存店铺入缓存
            redisTemplate.opsForHash().putAll(s,BeanUtil.beanToMap(shop,new HashMap<>(),
                    CopyOptions.create().setIgnoreNullValue(true).
                            setFieldValueEditor((s1, o) ->  o == null ? null : o.toString())));
            redisTemplate.expire(s,30+ RandomUtil.randomInt(0,10), TimeUnit.MINUTES);
            unlock(s);
        }
        return Result.ok(shop);
    }

    /** 旧版:把店铺按 Hash 结构写入 Redis 逻辑过期缓存。 */
    public Shop save2Redis(Long id,LocalDateTime Time){
        String s=CACHE_SHOP_LOGIC_KEY+id;
        Shop newshop = this.getById(id);
        if (newshop==null)
        {
            redisTemplate.opsForValue().set(CACHE_EMPTY_KEY+id,"");
            redisTemplate.expire(s,3, TimeUnit.MINUTES);
            return null;
        }
        RedisData redisData = new RedisData();
        redisData.setData(JSONUtil.toJsonStr(newshop));
        redisData.setExpireTime(Time.plusSeconds(RandomUtil.randomInt(0,10)));
        //保存店铺入缓存
        redisTemplate.opsForHash().putAll(s,BeanUtil.beanToMap(redisData,new HashMap<>(),
                CopyOptions.create().setIgnoreNullValue(true).
                        setFieldValueEditor((s1, o) ->  o == null ? null : o.toString())));
        return newshop;
    }

    /**
     * 旧版加锁:注意它拼出的锁 key 是 {@code lock:shop:} + 传入的完整缓存 key,
     * 与 {@link #tryLock(Long)} 的 {@code lock:shop:{id}} 不是同一把锁,两者互不影响。
     */
    public boolean lock(String key){
        String s = LOCK_SHOP_KEY+key;
        Boolean flag = redisTemplate.opsForValue().setIfAbsent(s, "ok");
        return BooleanUtil.isTrue(flag);
    }

    public void unlock(String key){
        String s = LOCK_SHOP_KEY+key;
        redisTemplate.delete(s);
    }
}
