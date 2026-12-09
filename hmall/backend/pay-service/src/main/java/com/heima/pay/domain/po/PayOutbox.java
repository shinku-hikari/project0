package com.heima.pay.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 支付成功事件 Outbox 实体：记录待发送到 RabbitMQ 的消息。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("pay_outbox")
public class PayOutbox implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 消息唯一 id，重试时保持不变，用于消费端幂等。
     */
    private String messageId;

    private String exchange;

    private String routingKey;

    /**
     * 消息体，当前存放业务订单号。
     */
    private String payload;

    /**
     * 0 待发送、1 已发送、2 发送失败、3 发送中。
     */
    private Integer status;

    private Integer retryCount;

    private LocalDateTime nextRetryTime;

    private String lastError;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
