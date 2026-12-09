package com.heima.order.service;

import com.heima.order.domain.po.MqErrorLog;
import com.heima.order.mapper.MqErrorLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 消息错误记录服务：把错误消息落库，避免只停留在日志里。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MqErrorLogService {

    private final MqErrorLogMapper errorLogMapper;

    /**
     * 保存一条错误消息。
     */
    public void saveError(String source, String messageId, String payload, String errorMsg) {
        try {
            MqErrorLog logRow = new MqErrorLog()
                    .setSource(source)
                    .setMessageId(messageId)
                    .setPayload(payload)
                    .setErrorMsg(errorMsg)
                    .setCreateTime(LocalDateTime.now());
            errorLogMapper.insert(logRow);
        } catch (Exception e) {
            // 错误处理链路本身不能再抛异常，否则消息会被反复重投。
            log.error("错误消息落库失败，source={}, messageId={}", source, messageId, e);
        }
    }
}
