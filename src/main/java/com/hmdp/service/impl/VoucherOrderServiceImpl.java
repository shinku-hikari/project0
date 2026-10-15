package com.hmdp.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Collections;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * <p>秒杀链路分工:本类只做「Lua 原子预扣库存 + 投递订单消息」,响应在毫秒级返回;
 * 真正的落库由 {@link SeckillOrderConsumer} 异步消费 Redis Stream 完成,起到削峰作用。</p>
 *
 * <p>★ [2026-10-15] 消费逻辑(原私有内部类 + 自注入代理)已整体移至 {@link SeckillOrderConsumer}。</p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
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

    /**
     * 秒杀下单:执行 Lua 脚本原子完成「校验库存 + 一人一单 + 扣减 + 投递消息」。
     *
     * <p>脚本返回码:0 成功;1 已售罄;2 重复下单;3 库存 key 不存在(活动未预热)。</p>
     */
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
        if (r== 3) {
            // ★ [2026-10-15] 新增返回码 3:库存 key 不存在(活动未预热),原脚本此处会直接报错
            log.warn("秒杀券库存未预热(Redis 中无库存 key),已拒绝请求: voucherId={}", voucherId);
            return Result.fail("秒杀尚未开始");
        }
        return Result.ok(orderId);
    }

    /**
     * 真正的落库逻辑,由消费者通过接口调用 —— 这样走的是 Spring 事务代理,事务才生效。
     * (早期版本在同类的子线程里直接 this 调用,事务会失效,所以才需要自注入代理那套写法。)
     */
    @Transactional
    public Result createVoucherOrder(VoucherOrder voucherOrder) {
        Long voucherId = voucherOrder.getVoucherId();
        // 乐观锁扣库存:确保数据只进行一次修改的情况下才修改
        boolean result = seckillVoucherService.update().setSql
                        ("stock = stock - 1").eq("voucher_id", voucherId)
                .gt("stock", 0).update();
        // 由 eq("stock", seckillVoucher.getStock()) 改为大于 0,允许数据被多个线程同时操作,只要保证库存大于 0 即可
        if (!result)
            return Result.fail("库存不足,优惠卷已售罄");
        // 一人一单的数据库侧兜底(Redis 已拦一层,这里防 Redis 数据缺失)
        if (query().eq("user_id",voucherOrder.getUserId()).eq("voucher_id", voucherId).count() > 0)
            return Result.fail("用户已购买,每人仅限一单");
        save(voucherOrder);
        return Result.ok(voucherOrder.getId());
    }

    // ==================================================================================
    // 以下是秒杀链路的历史实现,仅作演进记录保留,已不再启用:
    //
    //   第一代:RedisLock 手写分布式锁 + 乐观锁扣库存
    //   第二代:Redisson 分布式锁 + AopContext.currentProxy() 取事务代理
    //   第三代(当前):Lua 原子预扣 + Redis Stream 异步落库 —— 见上方 seckillVoucher
    // ==================================================================================
//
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
//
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
}
