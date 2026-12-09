package com.heima.order.enums;

import lombok.Getter;

/**
 * 订单状态枚举：统一定义订单状态码，避免业务代码直接写魔法数字。
 */
@Getter
public enum OrderStatus {

    UNPAID(1, "未付款"),
    PAID(2, "已付款,未发货"),
    DELIVERED(3, "已发货,未确认"),
    CONFIRMED(4, "确认收货,交易成功"),
    CLOSED(5, "交易取消,订单关闭"),
    FINISHED(6, "交易结束,已评价"),
    ;

    private final int code;
    private final String desc;

    OrderStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * 判断给定状态码是否与当前枚举一致。
     */
    // 【新增】值比较方法：数据库存的是 int，枚举不能直接用 == 比较，统一走这里避免空指针。
    public boolean equalsValue(Integer value) {
        return value != null && value == code;
    }
}
