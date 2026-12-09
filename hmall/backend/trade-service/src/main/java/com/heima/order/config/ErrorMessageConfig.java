package com.heima.order.config;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.rabbit.retry.RepublishMessageRecoverer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ErrorMessageConfig {

    //设置MessageRecoverer为RepublishMessageRecoverer
    @Bean
    public MessageRecoverer republishMessageRecover(RabbitTemplate rabbitTemplate){
        // 【修改】原代码发往不存在的 error.exchange；
        // 改为 ErrorQueueConfig 中声明的 error.direct 和 trade-service 路由键。
        return new RepublishMessageRecoverer(
                rabbitTemplate, ErrorQueueConfig.ERROR_EXCHANGE, ErrorQueueConfig.ERROR_ROUTING_KEY);
    }
}
