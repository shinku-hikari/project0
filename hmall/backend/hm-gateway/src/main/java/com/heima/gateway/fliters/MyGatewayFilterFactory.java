package com.heima.gateway.fliters;

import lombok.Data;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.OrderedGatewayFilter;
import org.springframework.cloud.gateway.filter.factory.GatewayFilterFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class MyGatewayFilterFactory implements GatewayFilterFactory <MyGatewayFilterFactory.config> {
    //定义工厂重构过滤器方法
    @Override
    public GatewayFilter apply(config config) {
        return new OrderedGatewayFilter(new GatewayFilter(){

            @Override
            public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
                String a = config.getA();
                String b = config.getB();
                String c = config.getC();
                System.out.println("a:"+a+" b:"+b+" c:"+c);
                return chain.filter(exchange);
            }
        }, 1);
    }
    @Data
    static class config{
        private String a;
        private String b;
        private String c;
    }
    //映射对应变量值
    @Override
    public List<String> shortcutFieldOrder() {
        return List.of("a", "b", "c");
    }

    // 返回当前配置类的类型，也就是内部的Config
    @Override
    public Class<config> getConfigClass() {
        return config.class;
    }
}
