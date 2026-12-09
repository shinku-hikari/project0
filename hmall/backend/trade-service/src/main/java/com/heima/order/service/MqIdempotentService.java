package com.heima.order.service;

import com.heima.order.mapper.MqConsumeLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 消息幂等服务：基于消费记录表判断消息是否重复。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MqIdempotentService {

    private final MqConsumeLogMapper consumeLogMapper;

    /**
     * 尝试登记消费记录。
     *
     * @return true 表示首次消费，可以继续业务逻辑；false 表示重复消息，应直接忽略。
     */
    // 【新增】Propagation.MANDATORY：要求调用方已经开启事务。
    // 这样“写消费记录”和“更新订单状态”在同一个事务中，业务失败时消费记录也会回滚，
    // 消息重投后才能再次处理。
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean tryConsume(String consumerGroup, String messageId, String bizKey) {
        int rows = consumeLogMapper.insertIgnore(consumerGroup, messageId, bizKey);
        if (rows == 0) {
            log.info("重复消息，已忽略：consumerGroup={}, messageId={}, bizKey={}",
                    consumerGroup, messageId, bizKey);
            return false;
        }
        return true;
    }
}
