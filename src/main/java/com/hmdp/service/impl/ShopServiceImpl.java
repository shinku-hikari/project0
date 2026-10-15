package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.entity.RedisData;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.cacheclient;
import org.apache.tomcat.util.buf.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.data.redis.repository.query.RedisQueryCreator;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.hmdp.Constant.RedisConstant.*;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Autowired
    private StringRedisTemplate redisTemplate;
    //缓存穿透,缓存空对象 缓存击穿,互斥锁
    @Autowired
    private cacheclient cacheclient;
    @Override
    public Result queryById(Long id) {
        //互斥锁解决击穿
        return queryByIdWithLock(id);
        //逻辑过期解决击穿
        //return queryByIdWithLogic(id);
//        return cacheclient.RedisQueryByIdWithLogic(CACHE_SHOP_LOGIC_KEY, id, Shop.class, this::getById);
        }
    //构建线程池
    private static final ExecutorService Cache_REBUILD_EXECUTOR= Executors.newFixedThreadPool(10);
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
                return queryById(id);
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
    public boolean lock(String key){
        String s = LOCK_SHOP_KEY+key;
        Boolean flag = redisTemplate.opsForValue().setIfAbsent(s, "ok");
        return BooleanUtil.isTrue(flag);
    }
    public void unlock(String key){
        String s = LOCK_SHOP_KEY+key;
        redisTemplate.delete(s);
    }

    @Override
    public Result updateShopById(Shop shop) {
        if (shop.getId()==null)
            return Result.fail("店铺id不能为空");
        updateById(shop);
        redisTemplate.delete(CACHE_SHOP_KEY+shop.getId());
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
        //TODO这段redis语句不熟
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
}
