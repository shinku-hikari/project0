package com.hmdp.Constant;

public class RedisConstant {
    public static final String LOGIN_CODE_KEY = "login:code:";
    public static final String CACHE_EMPTY_KEY = "cache:empty:";
    public static final String CACHE_SHOP_LOGIC_KEY ="cache:shop:logic:";
    public static final String LOCK_SHOP_KEY ="lock:shop:";
    public static final String CACHE_SHOP_KEY="cache:shop:";
    public static final String CACHE_SHOP_LIST_KEY="cache:shop:list";
    public static final String LOGIN_PHONE_KEY="login:phone:";
    public static final String LOGIN_TOKEN_KEY="login:token:";
    public static final String SECKILL_STOCK_KEY="seckill:stock:";
    public static final String SECKILL_ORDER_KEY="seckill:order:";
    // ---- 秒杀订单队列(消费者用) ----
    /** 秒杀订单消息队列(Redis Stream) */
    public static final String SECKILL_ORDER_STREAM="stream.orders";
    /** 死信队列:重试次数超限的消息转存于此,便于事后排查补偿 */
    public static final String SECKILL_ORDER_DLQ="stream.orders.dlq";
    /** 消费者组与消费者名 */
    public static final String SECKILL_ORDER_GROUP="g1";
    public static final String SECKILL_ORDER_CONSUMER="c1";
    /** 消息投递次数上限,达到后不再重试,转入死信队列 */
    public static final long SECKILL_MAX_DELIVERY=3L;
    public static final String BLOG_LIKE_KEY="blog:like:";
    public static final String FOLLOW_KEY="follow:";
    public static final String FEED_KEY="feed:";
    public static final String SHOP_GEO_KEY="shop:geo:";
    public static final String SIGN_USER_KEY="sign:user:";

    // ---- 多级缓存:L1 本地 Caffeine + L2 Redis ----
    /** 缓存失效广播频道:各实例订阅后清理自己 JVM 内的 L1 */
    public static final String CACHE_INVALIDATE_CHANNEL="cache:invalidate";
    /** L1 本地缓存容量上限(条目数),超出后按 Caffeine 的 W-TinyLFU 策略淘汰 */
    public static final long LOCAL_CACHE_MAX_SIZE=10000L;
    /** L1 本地缓存写入后过期时间(分钟)。设短是兜底:广播丢失时靠它自然失效 */
    public static final long LOCAL_CACHE_TTL_MINUTES=5L;
    /** 店铺缓存的逻辑过期时长(秒)。到点后仍返回旧值,由后台线程异步重建 */
    public static final long SHOP_LOGIC_EXPIRE_SECONDS=30L;
    /** 店铺缓存的物理 TTL(小时)。逻辑过期方案下 key 不会被 Redis 自动删除,用它兜底回收冷数据 */
    public static final long SHOP_CACHE_TTL_HOURS=24L;
    /** 店铺空值缓存的 TTL(秒),用于防穿透 */
    public static final long SHOP_NULL_TTL_SECONDS=120L;
    /** 店铺缓存重建锁的持有时长(秒)。必须设超时,否则持锁线程崩溃后锁永不释放 */
    public static final long SHOP_LOCK_TTL_SECONDS=10L;
}
