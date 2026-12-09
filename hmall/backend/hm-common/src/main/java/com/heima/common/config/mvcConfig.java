package com.heima.common.config;

import com.heima.common.interceptors.userInfoInterceptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@ConditionalOnClass(WebMvcConfigurer.class)
@Configuration
public class mvcConfig implements WebMvcConfigurer {
    //添加拦截器,但是目前该类无法被扫描,需要在resources下的META-INF下的spring.factories文件添加扫描路径
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new userInfoInterceptor());
    }
}
