package com.heima.common.config;

import com.heima.common.advice.CommonExceptionAdvice;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 统一异常处理自动装配：让所有 Servlet 类型的业务服务都能加载 CommonExceptionAdvice。
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = "org.springframework.web.bind.annotation.RestControllerAdvice")
public class CommonExceptionAdviceAutoConfiguration {

    /**
     * 注册统一异常处理器。
     */
    // 【新增】@Bean：把 CommonExceptionAdvice 交给 Spring 管理。
    // 单独放在自动装配里，是因为各业务服务的启动类只扫描自己的包，扫不到 hm-common。
    // @ConditionalOnMissingBean 保证业务方自己定义了异常处理器时不会被覆盖。
    @Bean
    @ConditionalOnMissingBean(CommonExceptionAdvice.class)
    public CommonExceptionAdvice commonExceptionAdvice() {
        return new CommonExceptionAdvice();
    }
}
