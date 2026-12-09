package com.heima.order.controller;

import com.heima.order.domain.dto.OrderFormDTO;
import com.heima.order.domain.vo.OrderVO;
import com.heima.order.service.IOrderService;
import com.heima.common.utils.BeanUtils;

import io.micrometer.core.annotation.Timed;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.annotations.Param;
import org.springframework.web.bind.annotation.*;

@Api(tags = "订单管理接口")
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@Slf4j
public class OrderController {
    private final IOrderService orderService;

    @ApiOperation("根据id查询订单")
    @GetMapping("{id}")
    public OrderVO queryOrderById(@Param ("订单id")@PathVariable("id") Long orderId) {
        log.info("查询订单：{}", orderId);
        return BeanUtils.copyBean(orderService.getById(orderId), OrderVO.class);
    }

    @ApiOperation("创建订单")
    @PostMapping
    // 【新增】@Timed：记录下单接口耗时和 P50/P95/P99，指标名 hmall.order.create.api。
    @Timed(value = "hmall.order.create.api", percentiles = {0.5, 0.95, 0.99})
    public Long createOrder(@RequestBody OrderFormDTO orderFormDTO){
        log.info("创建订单：{}", orderFormDTO);
        return orderService.createOrder(orderFormDTO);
    }

    @ApiOperation("标记订单已支付")
    @ApiImplicitParam(name = "orderId", value = "订单id", paramType = "path")
    @PutMapping("/{orderId}")
    public void markOrderPaySuccess(@PathVariable("orderId") Long orderId) {
        log.info("订单支付已成功：{}", orderId);
        orderService.markOrderPaySuccess(orderId);
    }
}
