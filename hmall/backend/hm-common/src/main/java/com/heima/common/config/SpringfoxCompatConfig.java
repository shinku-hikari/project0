package com.heima.common.config;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;
import springfox.documentation.spring.web.plugins.WebMvcRequestHandlerProvider;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;

/**
 * Springfox 与 Spring Boot 2.6+ Actuator 的兼容配置。
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = "springfox.documentation.spring.web.plugins.WebMvcRequestHandlerProvider")
public class SpringfoxCompatConfig {

    /**
     * 移除 Actuator 中使用 PathPatternParser 的 handler mapping。
     */
    // 【新增】BeanPostProcessor：在 Springfox 的 WebMvcRequestHandlerProvider 初始化后修改它。
    // Springfox 2.10.5 不认识 PathPatternParser，遇到 Actuator 的映射会抛
    // PatternsRequestCondition 空指针；这里把这类映射从 Springfox 的扫描列表中移除。
    // 必须是 static @Bean，保证 BeanPostProcessor 尽早注册。
    @Bean
    public static BeanPostProcessor springfoxHandlerProviderBeanPostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof WebMvcRequestHandlerProvider) {
                    customizeSpringfoxHandlerMappings(getHandlerMappings(bean));
                }
                return bean;
            }

            private <T extends RequestMappingInfoHandlerMapping> void customizeSpringfoxHandlerMappings(List<T> mappings) {
                // 【新增】getPatternParser() != null 表示该映射使用 PathPatternParser，Springfox 无法解析。
                mappings.removeIf(mapping -> mapping.getPatternParser() != null);
            }

            @SuppressWarnings("unchecked")
            private List<RequestMappingInfoHandlerMapping> getHandlerMappings(Object bean) {
                // 【新增】ReflectionUtils.findField：通过反射读取 Springfox 私有字段 handlerMappings。
                Field field = ReflectionUtils.findField(bean.getClass(), "handlerMappings");
                if (field == null) {
                    return Collections.emptyList();
                }
                ReflectionUtils.makeAccessible(field);
                try {
                    return (List<RequestMappingInfoHandlerMapping>) field.get(bean);
                } catch (IllegalAccessException e) {
                    // 反射失败不应该影响应用启动，返回空列表即可。
                    return Collections.emptyList();
                }
            }
        };
    }
}
