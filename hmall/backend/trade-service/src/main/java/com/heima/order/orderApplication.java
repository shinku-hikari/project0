package com.heima.order;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableFeignClients(basePackages = "com.heima.client", defaultConfiguration = com.heima.config.FeignConfig.class)
@MapperScan("com.heima.order.mapper")
@SpringBootApplication
// 【新增】@EnableScheduling：开启 Spring 定时任务，OrderTimeoutTask 的 @Scheduled 才会生效。
@EnableScheduling
public class orderApplication {
    public static void main(String[] args) {
        SpringApplication.run(orderApplication.class, args);
    }
}