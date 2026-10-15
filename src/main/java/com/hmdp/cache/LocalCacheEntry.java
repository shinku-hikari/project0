package com.hmdp.cache;

import java.time.LocalDateTime;

/**
 * L1 本地缓存的条目:业务值 + 逻辑过期时间。
 *
 * <p>L1 之所以也要带逻辑过期时间,是因为它挡在 L2 前面 —— 如果 L1 只判断「有没有」,
 * 那么只要 L1 还没被 TTL 淘汰,请求就永远不会走到 L2,也就永远发现不了数据已经逻辑过期,
 * 后台异步重建更无从触发,数据会一直旧到 L1 自身过期为止。
 *
 * @param <T> 业务数据类型
 */
public class LocalCacheEntry<T> {

    private final T value;
    private final LocalDateTime expireTime;

    public LocalCacheEntry(T value, LocalDateTime expireTime) {
        this.value = value;
        this.expireTime = expireTime;
    }

    public T getValue() {
        return value;
    }

    public LocalDateTime getExpireTime() {
        return expireTime;
    }

    /** 是否已逻辑过期。过期不代表不可用,调用方通常仍返回旧值并触发后台重建。 */
    public boolean isExpired() {
        return expireTime.isBefore(LocalDateTime.now());
    }
}
