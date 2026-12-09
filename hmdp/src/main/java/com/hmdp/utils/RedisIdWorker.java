package com.hmdp.utils;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

@Component
public class RedisIdWorker {
    @Resource
    private StringRedisTemplate redistemplate;
    private static final long BEGIN_TIMESTAMP=1153506420L;
    //基于redis生成唯一ID
    public long nextId(String keyPrefix){
        //生成时间戳
        long nowSecond = LocalDateTime.now().toEpochSecond(ZoneOffset.UTC);
        long timeStamp=nowSecond-BEGIN_TIMESTAMP;
        //根据订单数额生成序列号
        String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy:MM:dd"));
        Long count = redistemplate.opsForValue().increment("icr:" + keyPrefix + ":" + now);
        return timeStamp<<32 | count;
    }
}
