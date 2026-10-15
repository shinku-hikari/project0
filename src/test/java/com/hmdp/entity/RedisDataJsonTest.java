package com.hmdp.entity;

import cn.hutool.json.JSONUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 验证 RedisData 的 JSON 往返。
 *
 * <p>多级缓存把 RedisData 以 String + JSON 存进 Redis,而它的 expireTime 是 LocalDateTime。
 * Hutool 对 LocalDateTime 的默认序列化格式若与反序列化时的解析格式对不上,读回来就会变成 null
 * 或错误的时间。这个测试不依赖 Redis,用来在联调之前先把这一点钉死。
 */
class RedisDataJsonTest {

    @Test
    @DisplayName("RedisData 的 LocalDateTime 能正确 JSON 往返")
    void shouldRoundTripRedisData() {
        RedisData origin = new RedisData();
        origin.setData("{\"id\":1,\"name\":\"测试店铺\"}");
        // 去掉纳秒:JSON 里通常不带纳秒,避免精度差异干扰判断
        LocalDateTime expireTime = LocalDateTime.now().plusSeconds(30).withNano(0);
        origin.setExpireTime(expireTime);

        String json = JSONUtil.toJsonStr(origin);
        System.out.println("[序列化结果] " + json);

        RedisData back = JSONUtil.toBean(json, RedisData.class);

        assertNotNull(back.getExpireTime(),
                "expireTime 反序列化成了 null,Hutool 解析不了这种格式:" + json);
        assertEquals(origin.getData(), back.getData(), "data 字段往返不一致");
        assertEquals(expireTime, back.getExpireTime(), "expireTime 往返不一致");
    }

    @Test
    @DisplayName("含中文与特殊字符的店铺 JSON 能原样往返")
    void shouldPreserveChineseContent() {
        RedisData origin = new RedisData();
        String shopJson = "{\"id\":1,\"name\":\"陆家嘴小笼包·总店\",\"address\":\"世纪大道 1 号\"}";
        origin.setData(shopJson);
        origin.setExpireTime(LocalDateTime.now().plusSeconds(30).withNano(0));

        RedisData back = JSONUtil.toBean(JSONUtil.toJsonStr(origin), RedisData.class);

        assertEquals(shopJson, back.getData(), "店铺 JSON 内容在往返中被改动");
    }
}
