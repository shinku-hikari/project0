package com.heima.client;

import com.heima.FallBackFactory.itemFallBackFactory;
import com.heima.dto.ItemDTO;
import com.heima.dto.OrderDetailDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Collection;
import java.util.List;
//
@FeignClient(value = "item-service", fallbackFactory= itemFallBackFactory.class)
public interface itemClient {
    @GetMapping("/items")
    public List<ItemDTO> queryItemByIds(@RequestParam("ids") Collection<Long> ids);
    // 【修改】增加 orderId，item-service 用库存流水保证同一订单只扣减一次。
    @PutMapping("/items/stock/deduct")
    public void deductStock(@RequestParam("orderId") Long orderId,
                            @RequestBody List<OrderDetailDTO> items);
    // 【修改】返还库存同样传 orderId，防止关单重试重复返还。
    @PutMapping("/items/stock/restore")
    public void restoreStock(@RequestParam("orderId") Long orderId,
                             @RequestBody List<OrderDetailDTO> items);
    @PutMapping("/items")
    public void updateItem(@RequestBody ItemDTO item) ;
}
