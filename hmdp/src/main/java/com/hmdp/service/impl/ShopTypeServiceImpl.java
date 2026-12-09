package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.json.JSONUtil;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.hmdp.Constant.RedisConstant.CACHE_SHOP_LIST_KEY;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements IShopTypeService {

    @Autowired
    private StringRedisTemplate redisTemplate;
    @Override
    public List<ShopType> queryBySort() {
        String s = redisTemplate.opsForValue().get(CACHE_SHOP_LIST_KEY);
        if (s!=null)
        {   //我要转换成 List，并且 List 里面每个元素是 ShopType。
            List<ShopType> shopTypes = JSONUtil.toList(s, ShopType.class);
            return shopTypes;
        }
        List<ShopType> shopTypes = this.query().orderByAsc("sort").list();
        if (shopTypes==null)
            return null;
        redisTemplate.opsForValue().set(CACHE_SHOP_LIST_KEY,JSONUtil.toJsonStr(shopTypes));
        return shopTypes;
    }
}
