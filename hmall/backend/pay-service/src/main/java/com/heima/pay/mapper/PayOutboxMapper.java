package com.heima.pay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.heima.pay.domain.po.PayOutbox;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * Outbox 消息 Mapper：负责扫描待发送消息和恢复超时的发送中消息。
 */
public interface PayOutboxMapper extends BaseMapper<PayOutbox> {

    /**
     * 锁定一批待发送消息。
     */
    // 【新增】FOR UPDATE SKIP LOCKED：MySQL 8+ 的行锁语法。
    // 多实例同时扫描时，已被人锁住的行会被跳过，避免重复发送。
    // 该方法必须在事务中调用，否则行锁会立即释放。
    @Select("SELECT * FROM pay_outbox " +
            "WHERE status = #{status} AND next_retry_time <= NOW() " +
            "ORDER BY id LIMIT #{limit} FOR UPDATE SKIP LOCKED")
    List<PayOutbox> selectPendingForUpdate(@Param("status") int status, @Param("limit") int limit);

    /**
     * 把卡在“发送中”状态的消息恢复为待发送。
     */
    // 【新增】DATE_SUB + INTERVAL：MySQL 时间计算函数。
    // 中继进程在等待 MQ 确认时崩溃，消息会一直停留在 SENDING，
    // 这个补偿把超时的 SENDING 重新放回 PENDING。
    @Update("UPDATE pay_outbox SET status = 0, last_error = 'sending timeout' " +
            "WHERE status = 3 AND update_time < DATE_SUB(NOW(), INTERVAL #{seconds} SECOND)")
    int resetStaleSending(@Param("seconds") int seconds);
}
