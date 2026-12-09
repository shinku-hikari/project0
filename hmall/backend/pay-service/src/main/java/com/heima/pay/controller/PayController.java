package com.heima.pay.controller;

import com.heima.dto.PayOrderDTO;
import com.heima.enums.PayType;
import com.heima.pay.domain.dto.PayApplyDTO;
import com.heima.pay.domain.dto.PayOrderFormDTO;
import com.heima.pay.domain.po.PayOrder;
import com.heima.pay.domain.vo.PayOrderVO;
import com.heima.pay.service.IPayOrderService;
import com.heima.common.exception.BizIllegalException;
import com.heima.common.metrics.BusinessMetrics;
import com.heima.common.utils.BeanUtils;
import io.micrometer.core.annotation.Timed;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Api(tags = "支付相关接口")
@RestController
@RequestMapping("pay-orders")
@RequiredArgsConstructor
@Slf4j
public class PayController {

    private final IPayOrderService payOrderService;
    private final BusinessMetrics businessMetrics;

    @ApiOperation("生成支付单")
    @PostMapping
    public String applyPayOrder(@RequestBody PayApplyDTO applyDTO){
        log.info("生成支付单：{}", applyDTO);
        if(!PayType.BALANCE.equalsValue(applyDTO.getPayType())){
            // 目前只支持余额支付
            throw new BizIllegalException("抱歉，目前只支持余额支付");
        }
        return payOrderService.applyPayOrder(applyDTO);
    }

    @ApiOperation("尝试基于用户余额支付")
    @ApiImplicitParam(value = "支付单id", name = "id")
    @PostMapping("{id}")
    // 【新增】@Timed：Micrometer 注解，自动记录接口调用次数、耗时和分位数。
    // 需要 ObservabilityConfig 中注册的 TimedAspect 才能生效。
    @Timed(value = "hmall.pay.api", percentiles = {0.5, 0.95, 0.99})
    public void tryPayOrderByBalance(@PathVariable("id") Long id, @RequestBody PayOrderFormDTO payOrderFormDTO) throws InterruptedException {
        log.info("尝试基于用户余额支付：{}", payOrderFormDTO);
        payOrderFormDTO.setId(id);
        try {
            payOrderService.tryPayOrderByBalance(payOrderFormDTO);
        } catch (Exception e) {
            // 【新增】支付失败指标，和成功指标配对，便于计算支付成功率。
            businessMetrics.payFailed();
            throw e;
        }
    }

    @ApiOperation("查询支付单")
    @GetMapping
    public List<PayOrderVO> queryPayOrders(){
        log.info("查询支付单");
        return BeanUtils.copyList(payOrderService.list(), PayOrderVO.class);
    }

    @ApiOperation("根据id查询支付单")
    @GetMapping("/biz/{id}")
    public PayOrderDTO queryPayOrderByBizOrderNo(@PathVariable("id") Long id){
        log.info("根据id查询支付单：{}", id);
        PayOrder payOrder = payOrderService.lambdaQuery().eq(PayOrder::getBizOrderNo, id).one();
        return BeanUtils.copyBean(payOrder, PayOrderDTO.class);
    }

    @ApiOperation("根据业务订单号批量查询支付单")
    @PostMapping("/query-by-biz-ids")
    public List<PayOrderDTO> queryPayOrdersByBizIds(@RequestBody List<Long> bizOrderNos){
        // 【新增】对账接口：trade-service 按一批订单 id 查询支付单。
        log.info("批量查询支付单：{}", bizOrderNos);
        return payOrderService.queryByBizOrderNos(bizOrderNos);
    }
}
