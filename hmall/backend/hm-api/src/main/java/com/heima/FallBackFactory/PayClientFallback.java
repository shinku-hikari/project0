package com.heima.FallBackFactory;


import com.heima.client.PayClient;
import com.heima.dto.PayOrderDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;

import java.util.List;

@Slf4j
public class PayClientFallback implements FallbackFactory<PayClient> {
    @Override
    public PayClient create(Throwable cause) {
        return new PayClient() {
            @Override
            public PayOrderDTO queryPayOrderByBizOrderNo(Long id) {
                log.error("查询支付单失败，orderId={}", id, cause);
                return null;
            }

            @Override
            // 【新增】批量查询失败时抛异常，让对账任务跳过本轮。
            // 不能返回空列表，否则会把“查询失败”误判成“支付单不存在”，制造假差异。
            public List<PayOrderDTO> queryPayOrdersByBizIds(List<Long> bizOrderNos) {
                log.error("批量查询支付单失败，size={}", bizOrderNos == null ? 0 : bizOrderNos.size(), cause);
                throw new RuntimeException("批量查询支付单失败", cause);
            }
        };
    }
}