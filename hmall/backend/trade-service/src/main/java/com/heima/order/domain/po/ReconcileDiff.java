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
 * 对账差异实体：记录订单与支付单不一致的情况。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("reconcile_diff")
public class ReconcileDiff implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long orderId;

    /**
     * PAID_NOT_MARKED、MARKED_NOT_PAID、AMOUNT_MISMATCH。
     */
    private String diffType;

    private Integer expectedStatus;

    private Integer actualStatus;

    private String detail;

    /**
     * 0 未解决、1 已解决。
     */
    private Integer resolved;

    private LocalDateTime createTime;

    private LocalDateTime resolvedTime;
}
