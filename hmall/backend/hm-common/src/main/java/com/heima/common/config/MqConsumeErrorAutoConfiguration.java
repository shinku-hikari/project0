package com.heima.common.config;


import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
@Slf4j
@Configuration
@ConditionalOnClass(RabbitTemplate.class)
public class MqConsumeErrorAutoConfiguration {
    //获得应用配置的项目的项目名
    @Value("${spring.application.name}")
    private String applicationName;
    @Bean
    public DirectExchange exchange() {
        log.info("创建交换机：{}",applicationName+"error.direct");
        return ExchangeBuilder.
                directExchange("error.direct")
                .build();
    }
    @Bean
    public Queue queue(){
        log.info("创建队列：{}",applicationName+"error.queue");
        return QueueBuilder.
                durable(applicationName+"error.queue")
                .build();
    }
    @Bean
    public Binding binding(){
        log.info("绑定队列：{}",applicationName+"error.queue");
        return BindingBuilder.
                bind(queue()).
                to(exchange())
                .with(applicationName);
    }
}
