package com.heima.client;


import com.heima.FallBackFactory.PayClientFallback;
import com.heima.dto.PayOrderDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

@FeignClient(value = "pay-service", fallbackFactory = PayClientFallback.class)
public interface PayClient {
    /**
     * 根据交易订单id查询支付单
     * @param id 业务订单id
     * @return 支付单信息
     */
    @GetMapping("/pay-orders/biz/{id}")
    PayOrderDTO queryPayOrderByBizOrderNo(@PathVariable("id") Long id);

    /**
     * 根据业务订单号批量查询支付单。
     */
    // 【新增】对账使用批量接口，避免逐单 Feign 调用。
    @PostMapping("/pay-orders/query-by-biz-ids")
    List<PayOrderDTO> queryPayOrdersByBizIds(@RequestBody List<Long> bizOrderNos);
}