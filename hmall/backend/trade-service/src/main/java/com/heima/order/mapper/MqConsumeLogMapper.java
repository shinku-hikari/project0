package com.heima.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.heima.order.domain.po.MqConsumeLog;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/**
 * 消息消费记录 Mapper：通过唯一索引实现幂等插入。
 */
public interface MqConsumeLogMapper extends BaseMapper<MqConsumeLog> {

    /**
     * 插入消费记录；重复消息返回 0。
     */
    // 【新增】INSERT IGNORE：遇到唯一键冲突时不抛异常，而是返回受影响行数 0。
    // 相比先查后插，少一次查询，且并发下由数据库唯一索引保证原子性。
    @Insert("INSERT IGNORE INTO mq_consume_log (consumer_group, message_id, biz_key, status) " +
            "VALUES (#{consumerGroup}, #{messageId}, #{bizKey}, 1)")
    int insertIgnore(@Param("consumerGroup") String consumerGroup,
                     @Param("messageId") String messageId,
                     @Param("bizKey") String bizKey);
}
