package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.Constant.RedisConstant;
import com.hmdp.dto.Result;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IVoucherOrderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.RedisLock;
import com.hmdp.utils.UserHolder;
import org.redisson.Redisson;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.AopContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.hmdp.Constant.RedisConstant.SECKILL_ORDER_KEY;
import static com.hmdp.Constant.RedisConstant.SECKILL_STOCK_KEY;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {

    @Resource
    private SeckillVoucherServiceImpl seckillVoucherService;
    @Autowired
    private RedisIdWorker redisIdWorker;
    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private RedissonClient redissonClient;
    private static final DefaultRedisScript<Long> SEKKILL_SCRIPT;
    static {
        SEKKILL_SCRIPT = new DefaultRedisScript<>();
        SEKKILL_SCRIPT.setLocation(new ClassPathResource("sekKillVoucher.lua"));
        SEKKILL_SCRIPT.setResultType(Long.class);
    }
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    @Resource
    private IVoucherOrderService proxy;
    @PostConstruct
    private void init(){
        executor.submit(new voucherOrderHandler());
    }
    private class voucherOrderHandler implements Runnable{
        String queueName = "stream.orders";
        @Override
        public void run() {
            //
            while (true){
                try {
                    //从队列中获取消息
                    List<MapRecord<String, Object, Object>> list =
                            redisTemplate.opsForStream().read(
                                    Consumer.from("g1","c1"),
                                    StreamReadOptions.empty().block(Duration.ofSeconds(2)).count(1),
                                    StreamOffset.create(queueName, ReadOffset.from("0")));
                    //取出消息
                    if (list == null||list.isEmpty()){
                        //没有消息,继续下一次循环
                        continue;
                    }
                    MapRecord<String, Object, Object> record = list.get(0);
                    Map<Object, Object> recordValue = record.getValue();
                    VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(recordValue, new VoucherOrder(), true);
                    //处理订单
                    handleVoucherOrder(voucherOrder);
                    //确认订单已处理
                    redisTemplate.opsForStream().acknowledge(queueName,"g1",record.getId());
                }
                catch (Exception e)
                {
                    log.error("处理订单异常"+e);
                    handlePendingOrder();
                }
                    }
               }
        private void handlePendingOrder() {
            while (true){
                try {
                    List<MapRecord<String, Object, Object>> list =
                            redisTemplate.opsForStream().read(
                                    Consumer.from("g1","c1"),
                                    StreamReadOptions.empty().count(1),
                                    StreamOffset.create(queueName, ReadOffset.from("0")));
                    //取出消息
                    MapRecord<String, Object, Object> record = list.get(0);
                    if (record == null){
                        //消息处理完毕,结束循环
                        break;
                    }
                    Map<Object, Object> recordValue = record.getValue();
                    VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(recordValue, new VoucherOrder(), true);
                    //处理订单
                    handleVoucherOrder(voucherOrder);
                    //确认订单已处理
                    redisTemplate.opsForStream().acknowledge(queueName,"g1",record.getId());
                }
                catch (Exception x){
                    log.error("处理订单异常"+x);
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException ex) {
                        throw new RuntimeException(ex);
                    }
                }
            }
        }
    }

    //TODO复制黏贴的之后自己看  看门狗机制相关
    @Transactional
    public void handleVoucherOrder(VoucherOrder voucherOrder) {
        //1.获取用户
        Long userId = voucherOrder.getUserId();
        // 2.创建锁对象
        RLock redisLock = redissonClient.getLock("lock:order:" + userId);
        // 3.尝试获取锁
        boolean isLock = redisLock.tryLock();
        // 4.判断是否获得锁成功
        if (!isLock) {
            // 获取锁失败，直接返回失败或者重试
            log.error("不允许重复下单！");
            return;
        }
        try {
            //注意：由于是spring的事务是放在threadLocal中，此时的是多线程，事务会失效
            proxy.createVoucherOrder(voucherOrder);
        } finally {
            // 释放锁
            redisLock.unlock();
        }
    }

//    public Result seckillVoucher(Long voucherId) {
//        SeckillVoucher seckillVoucher = seckillVoucherService.getById(voucherId);
//        if (seckillVoucher.getBeginTime().isAfter(LocalDateTime.now())) {
//            return Result.fail("秒杀尚未开始");
//        }
//        else if (seckillVoucher.getEndTime().isBefore(LocalDateTime.now())) {
//            return Result.fail("秒杀已经结束");
//        }
//        if (seckillVoucher.getStock() < 1) {
//            return Result.fail("库存不足,优惠卷已售罄");
//        }
//        Long userId = UserHolder.getUser().getId();
//        RLock lock = redissonClient.getLock("order:" + userId);
////        RedisLock redisLock = new RedisLock("order:" + userId, redisTemplate);
////        boolean result = redisLock.tryLock( 3);
//        boolean result =lock.tryLock();
//        if (result){
//            try {
//                //由于直接调用类的方法是调用对象的方法,而想实现事务则需要调用spring代理的动态对象的方法,因此先获取动态对象
//                //toString是new一个String对象,intern使其只带值
//                IVoucherOrderService proxy =(IVoucherOrderService) AopContext.currentProxy();
//                return proxy.createVoucherOrder(voucherId);
//            }
//            finally {
//                lock.unlock();
//            }
//        }
//        else {
//            return Result.fail("请勿重复下单");
//        }
//    }
    @Override
    public Result seckillVoucher(Long voucherId) {
        long orderId = redisIdWorker.nextId("order");
        Long result=redisTemplate.execute(SEKKILL_SCRIPT,Collections.emptyList()
                ,voucherId.toString(),UserHolder.getUser().getId().toString()
                ,String.valueOf(orderId));
        int r = result.intValue();
        if (r== 1)
            return Result.fail("已售罄");
        if (r== 2)
            return Result.fail("请勿重复下单");
        return Result.ok(orderId);
    }

//    @Transactional
//    public Result createVoucherOrder(Long voucherId) {
//        //乐观锁,确保数据只进行一次修改的情况下才修改
//        boolean result = seckillVoucherService.update().setSql
//                        ("stock = stock - 1").eq("voucher_id", voucherId)
//                .gt("stock", 0).update();
////      由eq("stock", seckillVoucher.getStock())改为大于0,允许数据被多个线程同时操作,只要保证库存大于0即可
//        if (!result)
//            return Result.fail("库存不足,优惠卷已售罄");
//        Long userId = UserHolder.getUser().getId();
//        if (query().eq("user_id", userId).eq("voucher_id", voucherId).count() > 0)
//            return Result.fail("用户已购买,每人仅限一单");
//        VoucherOrder voucherOrder = new VoucherOrder();
//        voucherOrder.setVoucherId(voucherId);
//        //订单号
//        long orderId = redisIdWorker.nextId("order");
//        voucherOrder.setId(orderId);
//        voucherOrder.setUserId(userId);
//        save(voucherOrder);
//        return Result.ok(orderId);
//    }
@Transactional
public Result createVoucherOrder(VoucherOrder voucherOrder) {
    Long voucherId = voucherOrder.getVoucherId();
    //乐观锁,确保数据只进行一次修改的情况下才修改
    boolean result = seckillVoucherService.update().setSql
                    ("stock = stock - 1").eq("voucher_id", voucherId)
            .gt("stock", 0).update();
//      由eq("stock", seckillVoucher.getStock())改为大于0,允许数据被多个线程同时操作,只要保证库存大于0即可
    if (!result)
        return Result.fail("库存不足,优惠卷已售罄");
    if (query().eq("user_id",voucherOrder.getUserId()).eq("voucher_id", voucherId).count() > 0)
        return Result.fail("用户已购买,每人仅限一单");
    save(voucherOrder);
    return Result.ok(voucherOrder.getId());
}
}
