package com.heima.common.Listener;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;

@RequiredArgsConstructor
public class RepublishMessageRecoverer {
    @Value("${spring.application.name}")
    private String applicationName;
    private final RabbitTemplate rabbitTemplate;
    public void covert(Object Message) {
        rabbitTemplate.convertAndSend("error.direct",applicationName+"error.queue",Message);
    }
}
