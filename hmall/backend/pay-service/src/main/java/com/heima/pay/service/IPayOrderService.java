package com.heima.pay.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.heima.dto.PayOrderDTO;
import com.heima.pay.domain.dto.PayApplyDTO;
import com.heima.pay.domain.dto.PayOrderFormDTO;
import com.heima.pay.domain.po.PayOrder;

import java.util.Collection;
import java.util.List;


/**
 * <p>
 * 支付订单 服务类
 * </p>
 *
 * @author 虎哥
 * @since 2023-05-16
 */
public interface IPayOrderService extends IService<PayOrder> {

    String applyPayOrder(PayApplyDTO applyDTO);

    void tryPayOrderByBalance(PayOrderFormDTO payOrderFormDTO) throws InterruptedException;

    /**
     * 根据业务订单号批量查询支付单。
     */
    // 【新增】供 trade-service 对账任务批量查询，避免逐单 Feign 调用。
    List<PayOrderDTO> queryByBizOrderNos(Collection<Long> bizOrderNos);
}
