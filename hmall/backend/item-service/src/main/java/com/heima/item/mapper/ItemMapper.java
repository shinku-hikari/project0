package com.heima.item.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import com.heima.dto.OrderDetailDTO;
import com.heima.item.domain.po.Item;
import org.apache.ibatis.annotations.Update;

/**
 * <p>
 * 商品表 Mapper 接口
 * </p>
 *
 * @author 虎哥
 * @since 2023-05-05
 */
public interface ItemMapper extends BaseMapper<Item> {

    /**
     * 扣减库存：只有库存足够时才更新，返回受影响行数。
     */
    // 【修改】SQL 增加 stock >= #{num} 条件，返回 int 让调用方判断是否扣减成功。
    // 原实现没有库存条件，超额扣减时也会更新成功。
    @Update("UPDATE item SET stock = stock - #{num} WHERE id = #{itemId} AND stock >= #{num}")
    int updateStock(OrderDetailDTO orderDetail);

    /**
     * 返还库存：按商品 id 原子增加库存，返回受影响行数。
     */
    // 【新增】关单补偿使用，一条 SQL 完成累加，避免先查后改带来的并发覆盖。
    @Update("UPDATE item SET stock = stock + #{num} WHERE id = #{itemId}")
    int restoreStock(OrderDetailDTO orderDetail);
}
