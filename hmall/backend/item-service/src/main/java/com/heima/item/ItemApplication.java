package com.heima.item;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@MapperScan("com.heima.item.mapper")
@SpringBootApplication
// 【新增】@EnableAsync：开启 Spring 异步任务，ItemIndexService 的 @Async 才会生效。
@EnableAsync
public class ItemApplication {
    public static void main(String[] args) {
        SpringApplication.run(ItemApplication.class, args);
    }
}