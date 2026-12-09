package com.heima.pay.enums;

import lombok.Getter;

/**
 * Outbox 消息状态枚举：描述一条本地消息在发送链路中的位置。
 */
@Getter
public enum OutboxStatus {

    PENDING(0, "待发送"),
    SENT(1, "已发送"),
    FAILED(2, "发送失败"),
    SENDING(3, "发送中"),
    ;

    private final int code;
    private final String desc;

    OutboxStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
