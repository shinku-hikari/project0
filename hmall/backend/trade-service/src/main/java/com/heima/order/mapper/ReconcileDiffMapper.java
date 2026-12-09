package com.heima.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.heima.order.domain.po.ReconcileDiff;
import org.apache.ibatis.annotations.Insert;

/**
 * 对账差异 Mapper：按订单 + 差异类型做幂等写入。
 */
public interface ReconcileDiffMapper extends BaseMapper<ReconcileDiff> {

    /**
     * 插入或更新一条差异记录。
     */
    // 【新增】ON DUPLICATE KEY UPDATE：依赖唯一索引 uk_order_diff(order_id, diff_type)。
    // 同一订单同一类差异重复扫描时只更新，不会产生重复记录。
    // AS new 是 MySQL 8.0.19+ 的别名写法，避免使用已废弃的 VALUES() 函数。
    @Insert("INSERT INTO reconcile_diff " +
            "(order_id, diff_type, expected_status, actual_status, detail, resolved, create_time, resolved_time) " +
            "VALUES (#{orderId}, #{diffType}, #{expectedStatus}, #{actualStatus}, #{detail}, #{resolved}, NOW(), #{resolvedTime}) AS new " +
            "ON DUPLICATE KEY UPDATE " +
            "expected_status = new.expected_status, actual_status = new.actual_status, " +
            "detail = new.detail, resolved = new.resolved, resolved_time = new.resolved_time")
    int upsert(ReconcileDiff diff);
}
