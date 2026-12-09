package com.heima.item.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.heima.item.domain.po.StockLedger;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/**
 * 库存流水 Mapper：通过唯一索引实现幂等插入。
 */
public interface StockLedgerMapper extends BaseMapper<StockLedger> {

    /**
     * 插入一条库存流水；重复操作返回 0。
     */
    // 【新增】INSERT IGNORE：依赖 uk_order_item_type 唯一索引。
    // 同一订单、同一商品、同一操作类型只会成功插入一次，重复请求直接返回 0。
    @Insert("INSERT IGNORE INTO stock_ledger (order_id, item_id, num, type) " +
            "VALUES (#{orderId}, #{itemId}, #{num}, #{type})")
    int insertIgnore(@Param("orderId") Long orderId,
                     @Param("itemId") Long itemId,
                     @Param("num") Integer num,
                     @Param("type") Integer type);
}
