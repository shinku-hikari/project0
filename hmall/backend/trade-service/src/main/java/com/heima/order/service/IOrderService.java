package com.heima.order.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.heima.order.domain.dto.OrderFormDTO;
import com.heima.order.domain.po.Order;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2023-05-05
 */
public interface IOrderService extends IService<Order> {

    Long createOrder(OrderFormDTO orderFormDTO);

    /**
     * 标记订单已支付。
     *
     * @return true 表示本次真正完成了“未付款 -> 已付款”的状态变更；
     *         false 表示订单已处理过或当前状态不允许变更（幂等保护）。
     */
    // 【修改】返回值从 void 改为 boolean，调用方可以据此判断是否重复消费。
    boolean markOrderPaySuccess(Long orderId);

    /**
     * 关闭订单并返还库存。
     *
     * @return true 表示本次真正完成了“未付款 -> 已关闭”的状态变更和库存返还；
     *         false 表示订单已处理过，未重复返还库存。
     */
    // 【修改】返回值从 void 改为 boolean，供超时任务判断是否真正关单。
    boolean cancelOrder(Long orderId);
}
