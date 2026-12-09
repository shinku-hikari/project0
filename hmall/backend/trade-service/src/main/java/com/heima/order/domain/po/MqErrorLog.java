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
 * 消息错误记录实体：保存进入错误队列的消息，便于人工排查和补偿。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mq_error_log")
public class MqErrorLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 来源服务，例如 trade-service。
     */
    private String source;

    private String messageId;

    /**
     * 原始消息体。
     */
    private String payload;

    /**
     * 异常摘要。
     */
    private String errorMsg;

    private LocalDateTime createTime;
}
