package com.heima.common.config;


import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnClass(RabbitTemplate.class)
public class MqConfig {
    //手动指定消息转换器，默认使用SimpleMessageConverter
    @Bean
    public MessageConverter MqConverter() {
        Jackson2JsonMessageConverter jjct = new Jackson2JsonMessageConverter();
        jjct.setCreateMessageIds(true);//令转换消息时附上唯一id
        return jjct;
    }
}
