package com.heima.item.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.heima.common.domain.PageDTO;
import com.heima.dto.OrderDetailDTO;
import com.heima.item.domain.dto.ItemDTO;
import com.heima.item.domain.po.Item;
import com.heima.item.domain.quary.ItemPageQuery;

import java.io.IOException;
import java.util.Collection;
import java.util.List;

/**
 * <p>
 * 商品表 服务类
 * </p>
 *
 * @author 虎哥
 * @since 2023-05-05
 */
public interface IItemService extends IService<Item> {

    /**
     * 批量扣减库存。
     *
     * @param orderId 业务订单 id，用于库存流水幂等
     */
    // 【修改】增加 orderId，stock_ledger 通过 (orderId,itemId,type) 唯一键防重复扣减。
    void deductStock(Long orderId, List<OrderDetailDTO> items);

    /**
     * 批量返还库存。
     *
     * @param orderId 业务订单 id，用于库存流水幂等
     */
    // 【修改】增加 orderId，避免关单重试导致重复返还。
    void restoreStock(Long orderId, List<OrderDetailDTO> items);

    List<ItemDTO> queryItemByIds(Collection<Long> ids);

    /**
     * 根据商品 id 查询商品，优先走多级缓存。
     */
    // 【新增】单商品查询入口，供 ItemController 调用，避免直接 getById 绕过缓存。
    ItemDTO queryItemById(Long id);

    PageDTO<ItemDTO> queryByItem(ItemPageQuery query) throws IOException;
}
