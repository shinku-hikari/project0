package com.hmdp.utils;

import cn.hutool.core.lang.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.concurrent.TimeUnit;


public class RedisLock {
    private String name;
    private StringRedisTemplate stringRedisTemplate;
    private static final DefaultRedisScript<Long> LOCK_SCRIPT;
    static {
        LOCK_SCRIPT = new DefaultRedisScript<>();
        LOCK_SCRIPT.setLocation(new ClassPathResource("unlock.lua"));
        LOCK_SCRIPT.setResultType(Long.class);
    }
    public RedisLock(String name, StringRedisTemplate stringRedisTemplate) {
        this.name = name;
        this.stringRedisTemplate = stringRedisTemplate;
    }
    public static final String KEY_PREFIX = "lock:";
    private static final String ID_PREFIX = UUID.randomUUID().toString(true) + "-";
    public boolean tryLock(long timeout) {
        Long id = UserHolder.getUser().getId();
        //保证每个线程只能操作自己加上的锁
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent
                (KEY_PREFIX + name, ID_PREFIX+Thread.currentThread().getId(),timeout, TimeUnit.SECONDS);
        return Boolean.TRUE.equals(flag);
    }

    //基于lua保证锁释放的原子性
    public void unLock() {
        stringRedisTemplate.execute(LOCK_SCRIPT,
                Collections.singletonList(KEY_PREFIX + name),
                ID_PREFIX+Thread.currentThread().getId());
    }
//    public void unLock() {
//        String s =ID_PREFIX+Thread.currentThread().getId();
//        //不是很理解这段比较的作用,据说是防止删错锁
//        if (s.equals(stringRedisTemplate.opsForValue().get(KEY_PREFIX + name)))
//        stringRedisTemplate.delete(KEY_PREFIX +name);
//    }
}
