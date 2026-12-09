package com.heima.item.Listener;

import com.heima.item.cache.ItemCacheService;
import com.heima.item.event.ItemStockChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 库存变更事件监听器：事务提交后清理商品缓存。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ItemCacheInvalidationListener {

    private final ItemCacheService itemCacheService;

    /**
     * 处理库存变更事件。
     */
    // 【新增】@TransactionalEventListener(AFTER_COMMIT)：只在数据库事务提交后执行。
    // 如果库存更新回滚，不会误删缓存，也不会广播失效消息。
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStockChanged(ItemStockChangedEvent event) {
        try {
            itemCacheService.evict(event.getItemIds());
        } catch (Exception e) {
            // 缓存失效失败不回滚已提交的库存事务，下一次过期或查询会重新加载。
            log.error("商品缓存失效失败，ids={}", event.getItemIds(), e);
        }
    }
}
