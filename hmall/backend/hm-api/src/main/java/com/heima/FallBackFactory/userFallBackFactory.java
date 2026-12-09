package com.heima.FallBackFactory;

import com.heima.client.userClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class userFallBackFactory implements FallbackFactory<userClient> {
    @Override
    public userClient create(Throwable cause) {
        return new userClient() {
            @Override
            public void deductMoney(String pw, Integer amount) {
                log.info("扣减用户余额失败", cause);
                throw new RuntimeException("用户服务繁忙1");
            }
        };
    }
}
