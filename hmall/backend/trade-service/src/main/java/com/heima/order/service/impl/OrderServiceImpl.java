package com.heima.order.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.heima.client.cartClient;
import com.heima.client.itemClient;
import com.heima.dto.ItemDTO;
import com.heima.dto.OrderDetailDTO;
import com.heima.order.domain.dto.OrderFormDTO;
import com.heima.order.domain.po.Order;
import com.heima.order.domain.po.OrderDetail;
import com.heima.order.enums.OrderStatus;
import com.heima.order.mapper.OrderMapper;
import com.heima.order.service.IOrderDetailService;
import com.heima.order.service.IOrderService;
import com.heima.common.exception.BadRequestException;
import com.heima.common.metrics.BusinessMetrics;
import com.heima.common.utils.UserContext;
import io.seata.spring.annotation.GlobalTransactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2023-05-05
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OrderServiceImpl extends ServiceImpl<OrderMapper, Order> implements IOrderService {

//    private final IItemService itemService;
    private final IOrderDetailService detailService;
//    private final ICartService cartService;
    private final itemClient itemClient;
    private final cartClient cartClient;
    private final BusinessMetrics businessMetrics;

    //创建订单
    @Override
    @GlobalTransactional
    public Long createOrder(OrderFormDTO orderFormDTO) {
        log.info("创建订单：{}", orderFormDTO);
        // 1.订单数据
        Order order = new Order();
        // 1.1.查询商品
        List<OrderDetailDTO> detailDTOS = orderFormDTO.getDetails();
        // 1.2.获取商品id和数量的Map
        Map<Long, Integer> itemNumMap = detailDTOS.stream()
                .collect(Collectors.toMap(OrderDetailDTO::getItemId, OrderDetailDTO::getNum));
        Set<Long> itemIds = itemNumMap.keySet();
        // 1.3.查询商品
        List<ItemDTO> items =itemClient.queryItemByIds(itemIds);
        if (items == null || items.size() < itemIds.size()) {
            throw new BadRequestException("商品不存在");
        }
        // 1.4.基于商品价格、购买数量计算商品总价：totalFee
        int total = 0;
        for (ItemDTO item : items) {
            total += item.getPrice() * itemNumMap.get(item.getId());
        }
        order.setTotalFee(total);
        // 1.5.其它属性
        order.setPaymentType(orderFormDTO.getPaymentType());
        order.setUserId(UserContext.getUser());
        // 【修改】使用 OrderStatus 枚举代替魔法数字 1，统一订单状态定义。
        order.setStatus(OrderStatus.UNPAID.getCode());
        // 1.6.将Order写入数据库order表中
        save(order);
        // 【新增】下单成功指标，Prometheus 中可通过 hmall_order_created_total 查询。
        businessMetrics.orderCreated();

//        // 2.保存订单详情
        List<OrderDetail> details = buildDetails(order.getId(), items, itemNumMap);

        detailService.saveBatch(details);
        log.info("保存订单详情成功: {}",details);
        // 3.清理购物车商品
//        cartService.removeByItemIds(itemIds);

        cartClient.deleteCartItemByIds(itemIds);
        log.info("清空购物车成功: {}",itemIds);

        //4.扣减库存
        try {
//            itemService.deductStock(detailDTOS);
            // 【修改】传入订单 id，item-service 用库存流水保证扣减幂等。
            itemClient.deductStock(order.getId(), detailDTOS);
            log.info("库存扣除成功: {}",detailDTOS);
        } catch (Exception e) {
            throw new RuntimeException("库存不足！");
        }
        return order.getId();
    }

    @Override
    public boolean markOrderPaySuccess(Long orderId) {
        log.info("修改订单状态为已支付：{}", orderId);
        // 【新增】条件更新：只有当前状态是“未付款”时才改成“已付款”。
        // 这样重复消费同一条支付消息时，不会把已关闭的订单改成已支付。
        boolean changed = lambdaUpdate()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.UNPAID.getCode())
                .set(Order::getStatus, OrderStatus.PAID.getCode())
                .set(Order::getPayTime, LocalDateTime.now())
                .update();
        if (changed) {
            //todo
            // 【新增】只有真正完成状态变更才计数，重复消息不会虚增支付成功数。
            businessMetrics.orderPaid();
            log.info("订单状态更新成功：{}", orderId);
        } else {
            log.info("订单状态未变更，可能已处理过：{}", orderId);
        }
        return changed;
    }

    // 关闭订单并返还库存
    // 【新增】@GlobalTransactional：订单状态更新（trade 库）和库存返还（item 服务）跨服务，
    // 用 Seata 保证任一环节失败时整体回滚，避免“订单关了但库存没返还”。
    @GlobalTransactional
    @Override
    public boolean cancelOrder(Long orderId) {
        log.info("关闭订单并返还库存，订单id：{}", orderId);

        // 【修改】原代码只有 lambdaUpdate() 链，没有调用 update()，状态根本不会落库；
        // 这里补上 update()，并增加 status=1 的条件，保证只有未付款订单能被关闭。
        boolean changed = lambdaUpdate()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.UNPAID.getCode())
                .set(Order::getStatus, OrderStatus.CLOSED.getCode())
                .set(Order::getCloseTime, LocalDateTime.now())
                .update();
        if (!changed) {
            log.info("订单无需关闭，可能已支付或已关闭：{}", orderId);
            return false;
        }
        // 【新增】关单成功指标；重复扫描不会重复计数。
        businessMetrics.orderCancelled();

        List<OrderDetail> orderDetails = detailService.lambdaQuery()
                .eq(OrderDetail::getOrderId, orderId)
                .list();
        if (orderDetails == null || orderDetails.isEmpty()) {
            log.warn("订单 {} 没有订单详情，跳过库存返还", orderId);
            return true;
        }

        // 【修改】改为批量调用 item-service 的原子返还接口，
        // 不再先查商品再整条更新，避免并发下覆盖其他订单的库存变更。
        List<OrderDetailDTO> restoreItems = orderDetails.stream()
                .map(detail -> new OrderDetailDTO()
                        .setItemId(detail.getItemId())
                        .setNum(detail.getNum()))
                .collect(Collectors.toList());
        // 【修改】传入订单 id，避免关单重试导致重复返还。
        itemClient.restoreStock(orderId, restoreItems);
        log.info("订单 {} 库存返还完成", orderId);
        return true;
    }

    //创建订单详情
    private List<OrderDetail> buildDetails(Long orderId, List<ItemDTO> items, Map<Long, Integer> numMap) {
        log.info("创建订单详情：{}", orderId);
        List<OrderDetail> details = new ArrayList<>(items.size());
        for (ItemDTO item : items) {
            OrderDetail detail = new OrderDetail();
            detail.setName(item.getName());
            detail.setSpec(item.getSpec());
            detail.setPrice(item.getPrice());
            detail.setNum(numMap.get(item.getId()));
            detail.setItemId(item.getId());
            detail.setImage(item.getImage());
            detail.setOrderId(orderId);
            details.add(detail);
        }
        return details;
    }
}
