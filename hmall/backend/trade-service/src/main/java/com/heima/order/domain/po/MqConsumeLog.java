package com.heima.order.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 消息消费记录实体：用于判断同一条消息是否已经被处理过。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mq_consume_log")
public class MqConsumeLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 消费者组，例如 trade-pay-status。
     */
    private String consumerGroup;

    /**
     * 消息唯一 id。
     */
    private String messageId;

    /**
     * 业务键，例如订单 id，方便排查。
     */
    private String bizKey;

    /**
     * 1 表示已消费。
     */
    private Integer status;

    private LocalDateTime createTime;
}
