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
    // ★ [2026-10-15] 以下 5 个常量为秒杀消费者新增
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
}
