package com.heima.FallBackFactory;

import com.heima.client.itemClient;
import com.heima.dto.ItemDTO;
import com.heima.dto.OrderDetailDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;

import java.util.Collection;
import java.util.List;

//FallBackFactory的使用需要在client上配置
@Slf4j
public class itemFallBackFactory implements FallbackFactory<itemClient> {
    @Override
    public itemClient create(Throwable cause) {
        return new itemClient() {
            @Override
            public List<ItemDTO> queryItemByIds(Collection<Long> ids) {
                log.error("查询商品失败", cause);
                return List.of();
            }

            @Override
            public void deductStock(Long orderId, List<OrderDetailDTO> items) {
                log.error("扣减库存失败，orderId={}", orderId, cause);
                throw new RuntimeException("扣减库存失败");
            }

            @Override
            // 【新增】返还库存失败时必须抛异常，让 Seata 回滚订单关闭操作，
            // 不能静默吞掉，否则会出现“订单已关闭但库存未返还”。
            public void restoreStock(Long orderId, List<OrderDetailDTO> items) {
                log.error("返还库存失败，orderId={}", orderId, cause);
                throw new RuntimeException("返还库存失败");
            }

            @Override
            public void updateItem(ItemDTO item) {
                log.error("更新商品信息失败", cause);
                throw new RuntimeException("更新商品信息失败");
            }
        };
    }
}
