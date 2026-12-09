package com.heima.pay;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableFeignClients(basePackages = "com.heima.client", defaultConfiguration = com.heima.config.FeignConfig.class)
@MapperScan("com.heima.pay.mapper")
@SpringBootApplication
@ComponentScan("com.heima")
// 【新增】@EnableScheduling：开启定时任务，OutboxRelayTask 的 @Scheduled 才会生效。
@EnableScheduling
public class payApplication {
    public static void main(String[] args) {
        SpringApplication.run(payApplication.class, args);
    }
}