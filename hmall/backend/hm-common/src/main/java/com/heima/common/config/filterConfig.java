package com.heima.common.config;

import com.heima.common.filter.TraceIdFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnClass(name = "javax.servlet.Filter")
public class filterConfig {
    @Bean
    public TraceIdFilter traceIdFilter() {
        return new TraceIdFilter();
    }
}
