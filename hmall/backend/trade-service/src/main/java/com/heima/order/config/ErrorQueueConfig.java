package com.heima.order.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 错误队列配置：声明错误交换机、队列和绑定关系。
 */
@Configuration
public class ErrorQueueConfig {

    public static final String ERROR_EXCHANGE = "error.direct";
    public static final String ERROR_QUEUE = "trade-serviceerror.queue";
    public static final String ERROR_ROUTING_KEY = "trade-service";

    /**
     * 错误交换机。
     */
    @Bean
    public DirectExchange errorExchange() {
        return ExchangeBuilder.directExchange(ERROR_EXCHANGE).durable(true).build();
    }

    /**
     * 错误队列。
     */
    @Bean
    public Queue errorQueue() {
        return QueueBuilder.durable(ERROR_QUEUE).build();
    }

    /**
     * 绑定错误队列。
     */
    @Bean
    public Binding errorBinding() {
        // 【修改】原 ErrorMessageConfig 使用不存在的 error.exchange；
        // 这里统一使用 error.direct，和实际声明的交换机保持一致。
        return BindingBuilder.bind(errorQueue()).to(errorExchange()).with(ERROR_ROUTING_KEY);
    }
}
