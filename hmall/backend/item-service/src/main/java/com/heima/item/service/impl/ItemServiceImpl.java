package com.heima.item.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.heima.common.domain.PageDTO;
import com.heima.common.exception.BizIllegalException;
import com.heima.common.metrics.BusinessMetrics;
import com.heima.common.utils.BeanUtils;
import com.heima.dto.OrderDetailDTO;
import com.heima.item.cache.ItemCacheService;
import com.heima.item.domain.dto.ItemDTO;
import com.heima.item.domain.po.Item;
import com.heima.item.domain.quary.ItemPageQuery;
import com.heima.item.enums.StockChangeType;
import com.heima.item.event.ItemStockChangedEvent;
import com.heima.item.mapper.ItemMapper;
import com.heima.item.mapper.StockLedgerMapper;
import com.heima.item.service.IItemService;
import io.micrometer.core.annotation.Timed;
import lombok.extern.slf4j.Slf4j;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.index.query.BoolQueryBuilder;
import org.elasticsearch.index.query.QueryBuilders;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * <p>
 * 商品表 服务实现类
 * </p>
 *
 * @author 虎哥
 */
@Slf4j
@Service
public class ItemServiceImpl extends ServiceImpl<ItemMapper, Item> implements IItemService {
    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private ItemCacheService itemCacheService;
    @Autowired
    private RedissonClient redissonClient;
    @Autowired
    private ApplicationEventPublisher eventPublisher;
    @Autowired
    private BusinessMetrics businessMetrics;
    @Autowired
    private StockLedgerMapper stockLedgerMapper;
    @Autowired
    private RestHighLevelClient restHighLevelClient;
    // 【新增】@Timed：自动记录库存扣减耗时和分位数，指标名 hmall.stock.deduct。
    @Timed(value = "hmall.stock.deduct", percentiles = {0.5, 0.95, 0.99})
    @Override
    @Transactional
    public void deductStock(Long orderId, List<OrderDetailDTO> items) {
        // 【修改】先写库存流水，再扣库存。
        // 同一订单同一商品重复调用时，INSERT IGNORE 返回 0，跳过库存更新，实现幂等。
        for (OrderDetailDTO item : items) {
            int inserted = stockLedgerMapper.insertIgnore(
                    orderId, item.getItemId(), item.getNum(), StockChangeType.DEDUCT.getCode());
            if (inserted == 0) {
                log.info("重复扣减库存请求，已忽略：orderId={}, itemId={}", orderId, item.getItemId());
                continue;
            }
            int rows = baseMapper.updateStock(item);
            if (rows == 0) {
                // 流水和库存更新在同一事务中，抛异常会一起回滚。
                throw new BizIllegalException("库存不足，商品id：" + item.getItemId());
            }
        }
        List<Long> ids = items.stream().map(OrderDetailDTO::getItemId).collect(Collectors.toList());
        publishStockChanged(ids);
    }

    // 【新增】@Timed：记录库存返还耗时，指标名 hmall.stock.restore。
    @Timed(value = "hmall.stock.restore", percentiles = {0.5, 0.95, 0.99})
    @Override
    @Transactional
    public void restoreStock(Long orderId, List<OrderDetailDTO> items) {
        // 【修改】返还库存同样先写流水，避免关单重试导致重复返还。
        for (OrderDetailDTO item : items) {
            int inserted = stockLedgerMapper.insertIgnore(
                    orderId, item.getItemId(), item.getNum(), StockChangeType.RESTORE.getCode());
            if (inserted == 0) {
                log.info("重复返还库存请求，已忽略：orderId={}, itemId={}", orderId, item.getItemId());
                continue;
            }
            int rows = baseMapper.restoreStock(item);
            if (rows == 0) {
                throw new BizIllegalException("返还库存失败，商品不存在：" + item.getItemId());
            }
        }
        List<Long> ids = items.stream().map(OrderDetailDTO::getItemId).collect(Collectors.toList());
        publishStockChanged(ids);
    }

    /**
     * 发布库存变更事件，事务提交后清理多级缓存。
     */
    private void publishStockChanged(List<Long> ids) {
        // 【新增】ApplicationEventPublisher：发布 Spring 事件。
        // ItemCacheInvalidationListener 会在事务提交后执行缓存失效。
        eventPublisher.publishEvent(new ItemStockChangedEvent(ids));
    }

    @Override
    public List<ItemDTO> queryItemByIds(Collection<Long> ids) {
        if (ids.isEmpty())
        {
            Page<Item> page=new Page<>();
            page.setTotal(10);
            page.setPages(1);
            List<Item> records = lambdaQuery().page(page).getRecords();
            return records.stream().map(i -> BeanUtil.toBean(i, ItemDTO.class)).collect(Collectors.toList());
        }
        log.info("开始查询商品信息");
        List<Long> ItemIds= new ArrayList<>(ids);
        List<String> itemIds =ids.stream().map(id -> "item:"+id).collect(Collectors.toList());
        List<String> itemDTOs = redisTemplate.opsForValue().multiGet(itemIds);
        if (itemDTOs == null) {
            itemDTOs = Collections.emptyList();
        }
        List<Long> itemDTOList = new ArrayList<>();
        if (itemDTOs!=null){
            for (int i=0;i<itemIds.size();i++){
            if (itemDTOs.get(i)==null){
                itemDTOList.add(ItemIds.get(i));
            }
        }
        }
        List<String> ItemDTOList=itemDTOList.stream().map(id -> "item:"+id).collect(Collectors.toList());
        List<ItemDTO> list=new ArrayList<>();
        if (!itemDTOList.isEmpty()) {
            log.info("缓存未完全命中，从数据库中查询");
                    list = BeanUtils.copyList(listByIds(itemDTOList), ItemDTO.class);
                    Set<String> keys = list.stream().map(item -> "item:" + item.getId()).collect(Collectors.toSet());
                    log.info("开始写入缓存");
                    List<ItemDTO> finalList = list;
                    redisTemplate.executePipelined(
                            (RedisCallback<Object>) connection -> {
                                for (ItemDTO item : finalList) {
                                    String key =
                                            "item:" + item.getId();
                                    String value =
                                            JSONUtil.toJsonStr(item);
                                    long ttl =
                                            30 + RandomUtil.randomInt(10);
                                    connection.setEx(
                                            key.getBytes(),
                                            ttl * 60,
                                            value.getBytes()
                                    );
                                }
                                return null;
                            }
                    );
                    List<String> itemIdss = new ArrayList<>();
                    for (String id : ItemDTOList) {
                        if (!keys.contains(id)) {
                            itemIdss.add(id);
                        }
                    }
                    redisTemplate.executePipelined(
                            (RedisCallback<Object>) connection -> {
                                for (String itemId : itemIdss) {
                                    String value =
                                            "";
                                    long ttl =
                                            1 + RandomUtil.randomInt(10);
                                    connection.setEx(
                                            itemId.getBytes(),
                                            ttl * 10,
                                            value.getBytes()
                                    );
                                }
                                return null;
                            });
            log.info("缓存写入完成");
        }
        // 【新增】把数据库回源的批量结果回填 L1，后续单查可直接命中本地缓存。
        list.forEach(item -> itemCacheService.putL1(item.getId(), item));

        log.info("缓存命中，直接返回");
        List<ItemDTO> list1 = itemDTOs.stream()
                .filter(StrUtil::isNotBlank)
                .map(json -> JSONUtil.toBean(json, ItemDTO.class))
                .collect(Collectors.toList());
        // 【新增】L2 命中的批量结果也回填 L1。
        list1.forEach(item -> itemCacheService.putL1(item.getId(), item));
        list.addAll(list1);
        return list;
    }

    @Override
    public PageDTO<ItemDTO> queryByItem(ItemPageQuery query) throws IOException {
        SearchRequest searchRequest=new SearchRequest("items");
        BoolQueryBuilder boolQueryBuilder=new BoolQueryBuilder();
        if (StrUtil.isNotBlank(query.getBrand()))
            boolQueryBuilder.filter(QueryBuilders.termQuery("brand",query.getBrand()));
        if (StrUtil.isNotBlank(query.getCategory()))
            boolQueryBuilder.filter(QueryBuilders.termQuery("category",query.getCategory()));
        if (query.getMaxPrice()!=null)
            boolQueryBuilder.filter(QueryBuilders.rangeQuery("price").lte(query.getMaxPrice()));
        if (query.getMinPrice()!= null)
            boolQueryBuilder.filter(QueryBuilders.rangeQuery("price").gte(query.getMinPrice()));
        // 【修改】原代码查询字段名写成 "key"，但索引中没有该字段，关键字搜索永远无结果。
        // 这里改为与 items 索引 mapping 一致的 "name"。
        if (StrUtil.isNotBlank(query.getKey()))
            boolQueryBuilder.must(QueryBuilders.matchQuery("name",query.getKey()));
        boolQueryBuilder
                .filter(QueryBuilders.termQuery("status",1));
        searchRequest.source().query(boolQueryBuilder).size(query.getPageSize()).from((query.getPageNo()-1)*query.getPageSize());
        Integer pageSize = query.getPageSize();
        SearchResponse response = restHighLevelClient.search(searchRequest, RequestOptions.DEFAULT);
        List<ItemDTO> list = new ArrayList<>();
        response.getHits().forEach(hit -> {
            ItemDTO itemDTO = JSONUtil.toBean(hit.getSourceAsString(), ItemDTO.class);
            list.add(itemDTO);
        });
        PageDTO<ItemDTO> pageDTO =new PageDTO<>();
        pageDTO.setTotal(Objects.requireNonNull(response.getHits().getTotalHits()).value);
        pageDTO.setPages((response.getHits().getTotalHits().value+pageSize-1)/ pageSize);
        pageDTO.setList(list);
        return pageDTO;
    }

    @Override
    public ItemDTO queryItemById(Long id) {
        // 1. L1 Caffeine 本地缓存
        ItemDTO l1 = itemCacheService.getL1(id);
        if (l1 != null) {
            businessMetrics.cacheL1Hit();
            return l1;
        }

        // 2. L2 Redis 缓存
        ItemCacheService.L2Value l2 = itemCacheService.getL2(id);
        if (l2.isPresent()) {
            businessMetrics.cacheL2Hit();
            if (l2.getValue() != null) {
                itemCacheService.putL1(id, l2.getValue());
            }
            return l2.getValue();
        }

        // 3. L1/L2 都未命中，使用 Redisson 分布式锁保护回源
        RLock lock = redissonClient.getLock("lock:item:" + id);
        boolean locked = false;
        try {
            // 【新增】RLock.tryLock(等待时间, 租期, 单位)：最多等 200ms，锁 10 秒后自动释放。
            // 多实例同时未命中时，只有一个实例能查库并回填缓存。
            locked = lock.tryLock(200, 10, TimeUnit.SECONDS);
            if (!locked) {
                // 没抢到锁：短暂等待其他实例回填 L2 缓存。
                for (int i = 0; i < 3; i++) {
                    Thread.sleep(50);
                    ItemCacheService.L2Value retry = itemCacheService.getL2(id);
                    if (retry.isPresent()) {
                        businessMetrics.cacheL2Hit();
                        if (retry.getValue() != null) {
                            itemCacheService.putL1(id, retry.getValue());
                        }
                        return retry.getValue();
                    }
                }
                // 降级：直接读库，不写缓存，避免无锁写缓存造成并发覆盖。
                log.warn("获取商品缓存锁失败，降级查库，id={}", id);
                Item item = getById(id);
                return item == null ? null : BeanUtils.copyBean(item, ItemDTO.class);
            }

            // 双重检查，防止等锁期间其他线程已经回填。
            l1 = itemCacheService.getL1(id);
            if (l1 != null) {
                businessMetrics.cacheL1Hit();
                return l1;
            }
            l2 = itemCacheService.getL2(id);
            if (l2.isPresent()) {
                businessMetrics.cacheL2Hit();
                if (l2.getValue() != null) {
                    itemCacheService.putL1(id, l2.getValue());
                }
                return l2.getValue();
            }

            Item item = getById(id);
            if (item == null) {
                // 空值缓存，防止缓存穿透。
                itemCacheService.putNegative(id);
                return null;
            }
            ItemDTO dto = BeanUtils.copyBean(item, ItemDTO.class);
            itemCacheService.put(id, dto);
            businessMetrics.cacheRebuild();
            return dto;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("等待商品缓存锁被中断，id={}", id);
            Item item = getById(id);
            return item == null ? null : BeanUtils.copyBean(item, ItemDTO.class);
        } finally {
            // 【新增】isHeldByCurrentThread：只释放当前线程持有的锁，避免误释放其他线程的锁。
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
