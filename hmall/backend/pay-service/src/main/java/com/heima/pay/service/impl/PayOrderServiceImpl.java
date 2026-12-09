package com.heima.pay.service.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.heima.client.userClient;
import com.heima.common.exception.BizIllegalException;
import com.heima.common.metrics.BusinessMetrics;
import com.heima.common.utils.BeanUtils;
import com.heima.common.utils.UserContext;
import com.heima.dto.PayOrderDTO;
import com.heima.enums.PayStatus;
import com.heima.pay.domain.dto.PayApplyDTO;
import com.heima.pay.domain.dto.PayOrderFormDTO;
import com.heima.pay.domain.po.PayOrder;
import com.heima.pay.mapper.PayOrderMapper;
import com.heima.pay.service.IPayOrderService;
import com.heima.pay.service.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * <p>
 * 支付订单 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2023-05-16
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayOrderServiceImpl extends ServiceImpl<PayOrderMapper, PayOrder> implements IPayOrderService {

//    private final IUserService userService;
//
//    private final IOrderService orderService;
    private final userClient userClient;

    private final OutboxService outboxService;

    private final BusinessMetrics businessMetrics;
    @Override
    public String applyPayOrder(PayApplyDTO applyDTO) {
        log.info("开始处理支付下单业务：{}", applyDTO);
        // 1.幂等性校验
        PayOrder payOrder = checkIdempotent(applyDTO);
        // 2.返回结果
        return payOrder.getId().toString();
    }

    //余额支付
    @Override
    @Transactional
    public void tryPayOrderByBalance(PayOrderFormDTO payOrderFormDTO) {
        log.info("开始处理余额支付业务：{}", payOrderFormDTO);
//        // 1.查询支付单
        PayOrder po = getById(payOrderFormDTO.getId());
        // 2.判断状态
        if(!PayStatus.WAIT_BUYER_PAY.equalsValue(po.getStatus())){
            // 订单不是未支付，状态异常
            throw new BizIllegalException("交易已支付或关闭！");
        }
        // 3.尝试扣减余额
        userClient.deductMoney(payOrderFormDTO.getPw(), po.getAmount());
        log.info("余额扣减成功: {}",payOrderFormDTO);
        // 4.修改支付单状态
        boolean success = markPayOrderSuccess(payOrderFormDTO.getId(), LocalDateTime.now());
        if (!success) {
            throw new BizIllegalException("交易已支付或关闭！");
        }
        // 5.修改订单状态
//        Order order = new Order();
//        order.setId(po.getBizOrderNo());
//        order.setStatus(2);
//        order.setPayTime(LocalDateTime.now());
//        orderService.updateById(order);

//        orderClient.markOrderPaySuccess(po.getBizOrderNo());
        // 【修改】不再直接发送 MQ，而是把“支付成功”事件写入本地 Outbox。
        // 支付状态更新和 Outbox 写入在同一个本地事务中，避免“扣款成功但消息丢了”。
        // 真正的 MQ 发送由 OutboxRelayTask 定时完成，失败会退避重试。
        outboxService.savePaySuccessEvent(po.getBizOrderNo());
        // 【新增】余额支付成功指标。
        businessMetrics.paySuccess();
        log.info("支付成功事件已进入 Outbox，等待中继发送");
    }

    //更新订单状态为已支付
    public boolean markPayOrderSuccess(Long id, LocalDateTime successTime) {
        log.info("修改支付单状态为已支付：{}", id);
        return lambdaUpdate()
                .set(PayOrder::getStatus, PayStatus.TRADE_SUCCESS.getValue())
                .set(PayOrder::getPaySuccessTime, successTime)
                .eq(PayOrder::getId, id)
                // 支付状态的乐观锁判断
                .in(PayOrder::getStatus, PayStatus.NOT_COMMIT.getValue(), PayStatus.WAIT_BUYER_PAY.getValue())//乐观锁
                .update();
    }


    //对订单的存在性检验,若不存在则创建
    private PayOrder checkIdempotent(PayApplyDTO applyDTO) {
        log.info("检验订单存在性,不存在则创建：{}", applyDTO);
        // 1.首先查询支付单
        PayOrder oldOrder = queryByBizOrderNo(applyDTO.getBizOrderNo());
        // 2.判断是否存在
        if (oldOrder == null) {
            log.info("订单不存在,写入新订单: {}",oldOrder);
            // 不存在支付单，说明是第一次，写入新的支付单并返回
            PayOrder payOrder = buildPayOrder(applyDTO);
            payOrder.setPayOrderNo(IdWorker.getId());
            save(payOrder);
            return payOrder;
        }
        // 3.旧单已经存在，判断是否支付成功
        if (PayStatus.TRADE_SUCCESS.equalsValue(oldOrder.getStatus())) {
            // 已经支付成功，抛出异常
            throw new BizIllegalException("订单已经支付！");
        }
        // 4.旧单已经存在，判断是否已经关闭
        if (PayStatus.TRADE_CLOSED.equalsValue(oldOrder.getStatus())) {
            // 已经关闭，抛出异常
            throw new BizIllegalException("订单已关闭");
        }
        // 5.旧单已经存在，判断支付渠道是否一致
        if (!StringUtils.equals(oldOrder.getPayChannelCode(), applyDTO.getPayChannelCode())) {
            // 支付渠道不一致，需要重置数据，然后重新申请支付单
            log.info("支付渠道不一致，需要重置数据，然后重新申请支付单: {}",oldOrder);
            PayOrder payOrder = buildPayOrder(applyDTO);
            payOrder.setId(oldOrder.getId());
            payOrder.setQrCodeUrl("");
            updateById(payOrder);
            payOrder.setPayOrderNo(oldOrder.getPayOrderNo());
            return payOrder;
        }
        // 6.旧单已经存在，且可能是未支付或未提交，且支付渠道一致，直接返回旧数据
        return oldOrder;
    }

    //创建订单
    private PayOrder buildPayOrder(PayApplyDTO payApplyDTO) {
        log.info("创建支付单：{}", payApplyDTO);
        // 1.数据转换
        PayOrder payOrder = BeanUtils.toBean(payApplyDTO, PayOrder.class);
        // 2.初始化数据
        payOrder.setPayOverTime(LocalDateTime.now().plusMinutes(120L));//设置超时时间
        payOrder.setStatus(PayStatus.WAIT_BUYER_PAY.getValue());//设置订单状态为等待支付
        payOrder.setBizUserId(UserContext.getUser());//设置用户id
        return payOrder;
    }
    //通过订单号查询支付单
    public PayOrder queryByBizOrderNo(Long bizOrderNo) {
        log.info("通过订单号查询支付单：{}", bizOrderNo);
        return lambdaQuery()
                .eq(PayOrder::getBizOrderNo, bizOrderNo)
                .one();
    }

    @Override
    public List<PayOrderDTO> queryByBizOrderNos(Collection<Long> bizOrderNos) {
        // 【新增】批量查询：一次 SQL 查回多个业务订单对应的支付单。
        if (bizOrderNos == null || bizOrderNos.isEmpty()) {
            return Collections.emptyList();
        }
        List<PayOrder> orders = lambdaQuery()
                .in(PayOrder::getBizOrderNo, bizOrderNos)
                .list();
        return BeanUtils.copyList(orders, PayOrderDTO.class);
    }
}
