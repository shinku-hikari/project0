package com.heima.item.event;

import java.util.List;

/**
 * 商品库存变更事件：库存扣减或返还后发布，用于缓存失效和索引同步。
 */
public class ItemStockChangedEvent {

    private final List<Long> itemIds;

    public ItemStockChangedEvent(List<Long> itemIds) {
        this.itemIds = itemIds;
    }

    /**
     * 获取发生库存变更的商品 id。
     */
    public List<Long> getItemIds() {
        return itemIds;
    }
}
