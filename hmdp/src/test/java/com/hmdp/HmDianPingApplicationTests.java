package com.hmdp;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.entity.RedisData;
import com.hmdp.entity.Shop;
import com.hmdp.service.IShopService;
import com.hmdp.service.impl.ShopServiceImpl;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.SystemConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.hmdp.Constant.RedisConstant.SHOP_GEO_KEY;
import static java.util.stream.Collectors.groupingBy;
import static jdk.nashorn.internal.runtime.regexp.joni.Config.log;

@SpringBootTest
class HmDianPingApplicationTests {

@Resource
    private ShopServiceImpl shopService;
@Resource
    private RedisIdWorker redisIdWorker;
@Autowired
private StringRedisTemplate redisTemplate;
 @Test
    public void testSave() {
     List<Shop> list = shopService.list();
     //按typeId分组
     Map<Long, List<Shop>> listMap =
             list.stream().collect(groupingBy(Shop::getTypeId));
     for (Map.Entry<Long, List<Shop>> entry : listMap.entrySet()) {
         Long key = entry.getKey();
         String ShopKey=SHOP_GEO_KEY+key;
         List<Shop> value = entry.getValue();
         List<RedisGeoCommands.GeoLocation<String>> locations = new ArrayList<>(value.size());
         for (Shop shop : value) {
             //添加店铺地理坐标入集合
             locations.add(new RedisGeoCommands.GeoLocation<>(
                     shop.getId().toString(),
                     new Point(shop.getX(),shop.getY())
             ));
         }
         //将请求一次性发送加快速度
         redisTemplate.opsForGeo().add(ShopKey,locations);
     }
 }
 @Test
    public void testWay()  {
    String[] args =new String[1000];
     for (int i = 0; i < 1000000; i++) {
         int x=i%1000;
         args[x]="user_"+i;
         if (x==999)
             redisTemplate.opsForHyperLogLog().add("hll1",args);
     }
     System.out.println(redisTemplate.opsForHyperLogLog().size("hll1"));
 }
}
