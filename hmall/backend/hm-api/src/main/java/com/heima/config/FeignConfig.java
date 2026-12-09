package com.heima.config;

import com.heima.FallBackFactory.PayClientFallback;
import com.heima.FallBackFactory.itemFallBackFactory;
import com.heima.common.utils.UserContext;
import feign.Logger;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;

//在需要使用FeignConfig的项目的启动类中用注解进行配置
public class FeignConfig {
    @Bean
    public Logger.Level feignLoggerLevel() {
        return Logger.Level.FULL;
    }

    //配置feign的拦截器来传递用户信息
    @Bean
    public RequestInterceptor requestInterceptor() {
        return new RequestInterceptor() {
            public void apply(RequestTemplate requestTemplate) {
                Long userId = UserContext.getUser();
                //从线程池中获取用户id,不为空则存入头
                if (userId != null)
                    requestTemplate.header("user-info", userId.toString());
//                ServletRequestAttributes attributes =
//                        (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
//                if (attributes != null) {
//                    HttpServletRequest request = attributes.getRequest();
//                    String authorization = request.getHeader("authorization");
//                    if (authorization != null) {
//                        requestTemplate.header("authorization", authorization);
//                    }
//                }
            }
        };
    }

    @Bean
    public itemFallBackFactory cartFallBackFactory() {
        return new itemFallBackFactory();
    }
    @Bean
    public PayClientFallback payClientFallback() {
        return new PayClientFallback();
    }

    @Bean
    public RequestInterceptor traceIdInterceptor() {
        return template -> {

            String traceId = MDC.get("traceId");

            if (traceId != null) {
                template.header("traceId", traceId);
            }
        };
    }
}