package com.heima.order.service;

import com.heima.order.domain.po.ReconcileDiff;
import com.heima.order.mapper.ReconcileDiffMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 对账差异服务：统一封装差异记录写入。
 */
@Service
@RequiredArgsConstructor
public class ReconcileDiffService {

    private final ReconcileDiffMapper reconcileDiffMapper;

    /**
     * 记录一条对账差异。
     */
    public void record(Long orderId, String diffType, Integer expectedStatus, Integer actualStatus,
                       String detail, boolean resolved) {
        ReconcileDiff diff = new ReconcileDiff()
                .setOrderId(orderId)
                .setDiffType(diffType)
                .setExpectedStatus(expectedStatus)
                .setActualStatus(actualStatus)
                .setDetail(detail)
                .setResolved(resolved ? 1 : 0)
                .setResolvedTime(resolved ? LocalDateTime.now() : null);
        reconcileDiffMapper.upsert(diff);
    }
}
