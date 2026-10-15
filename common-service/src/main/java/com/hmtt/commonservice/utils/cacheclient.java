package com.hmtt.commonservice.utils;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.json.JSONUtil;

import com.hmtt.commonservice.dto.Result;
import com.hmtt.commonservice.entity.RedisData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static com.hmtt.commonservice.Constant.RedisConstant.*;


@Component
@Slf4j
public class cacheclient {

        @Autowired
        private StringRedisTemplate redisTemplate;
        //构建线程池
        private static final ExecutorService Cache_REBUILD_EXECUTOR= Executors.newFixedThreadPool(10);
    public <T,ID> Result RedisQueryByIdWithLogic(String preStr,ID id,Class<T> type,Function<ID, T> getById) {
        String s=preStr+id;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(s);
        if (entries.size()==0){
            return Result.fail("未存入该热点数据");
        }
        RedisData redisData = BeanUtil.fillBeanWithMap(entries, new RedisData(), false);
        LocalDateTime expireTime =LocalDateTime.parse(entries.get("expireTime").toString());
        String data =redisData.getData();
        T shop = JSONUtil.toBean(data,type);
        if (expireTime.isAfter(LocalDateTime.now()))
        {
            return Result.ok(shop);
        }
        else {
            if (lock(""+id))
            {
                    Cache_REBUILD_EXECUTOR.submit(() -> {
                    T target = save2Redis(id,LocalDateTime.now(),type,getById);
                    if (target==null)
                        return Result.fail("未载入该热点");
                    unlock(""+id);
                    return Result.ok(target);
                });
            }
            return Result.ok(shop);
        }
    }
    public <T,ID> T save2Redis(ID id, LocalDateTime Time, Class<T> type, Function<ID, T> getById){
        String s=CACHE_SHOP_LOGIC_KEY+id;
        T target= getById.apply(id);
        if (target==null)
        {
            redisTemplate.opsForValue().set(CACHE_EMPTY_KEY+id,"");
            redisTemplate.expire(s,3, TimeUnit.MINUTES);
            return null;
        }
        RedisData redisData = new RedisData();
        redisData.setData(JSONUtil.toJsonStr(target));
        redisData.setExpireTime(Time.plusSeconds(RandomUtil.randomInt(100,1000)));
        //保存店铺入缓存
        redisTemplate.opsForHash().putAll(s,BeanUtil.beanToMap(redisData,new HashMap<>(),
                CopyOptions.create().setIgnoreNullValue(true).
                        setFieldValueEditor((s1, o) ->  o == null ? null : o.toString())));
        return target;
    }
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
