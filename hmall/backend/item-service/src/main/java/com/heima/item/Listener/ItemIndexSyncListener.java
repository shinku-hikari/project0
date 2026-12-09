package com.heima.item.Listener;

import com.heima.item.event.ItemStockChangedEvent;
import com.heima.item.service.ItemIndexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 库存变更事件监听器：事务提交后异步同步商品索引。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ItemIndexSyncListener {

    private final ItemIndexService itemIndexService;

    /**
     * 处理库存变更事件。
     */
    // 【新增】@TransactionalEventListener(AFTER_COMMIT)：事务提交后才触发同步，
    // 避免数据库回滚但 ES 已经更新的情况。
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStockChanged(ItemStockChangedEvent event) {
        try {
            itemIndexService.syncAsync(event.getItemIds());
        } catch (Exception e) {
            // 线程池满时 TaskRejectedException 会在这里被捕获，不影响主事务。
            log.error("提交商品索引同步任务失败，ids={}", event.getItemIds(), e);
        }
    }
}
