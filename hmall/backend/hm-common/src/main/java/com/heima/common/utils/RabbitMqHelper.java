package com.heima.common.utils;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
@RequiredArgsConstructor
public class RabbitMqHelper {
    private final  RabbitTemplate rabbitTemplate;
    public void convertAndSend(String exchange, String routingKey, Object message) {
        //指定交换机名exchange,路由键routingKey,消息message,然后发送消息
       rabbitTemplate.convertAndSend(exchange, routingKey, message);
    }
    public void sendDelayMessage(String exchange, String routingKey, Object msg, int delay){
        rabbitTemplate.convertAndSend(exchange,routingKey,msg,
                message -> {
                message.getMessageProperties().setDelay(delay);
                return message;
                }
                );
    }

    //TODO
    public void sendMessageWithConfirm(String exchange, String routingKey, Object msg, int maxRetries){
    }
}
