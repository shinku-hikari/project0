package com.heima.item.enums;

import lombok.Getter;

/**
 * 库存变更类型：区分扣减和返还，用于库存流水唯一键。
 */
@Getter
public enum StockChangeType {

    DEDUCT(1, "扣减"),
    RESTORE(2, "返还"),
    ;

    private final int code;
    private final String desc;

    StockChangeType(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
