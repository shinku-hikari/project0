package com.heima.common.filter;

import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;

import javax.servlet.*;
import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;

@Slf4j
public class TraceIdFilter implements Filter {
    @Override
    public void doFilter(ServletRequest request,
                         ServletResponse response,
                         FilterChain chain)
            throws IOException, ServletException {
        boolean putByThisFilter = false;
        try {
            HttpServletRequest req = (HttpServletRequest) request;

            // 【新增】接入 Sleuth 后，MDC 中可能已经有链路追踪生成的 traceId。
            // 这里优先复用它，避免手写 8 位 id 覆盖 Sleuth 的 traceId，导致日志和 Zipkin 对不上。
            String traceId = MDC.get("traceId");
            if (traceId == null) {
                traceId = req.getHeader("traceId");
                if (traceId == null) {
                    traceId = UUID.randomUUID()
                            .toString()
                            .replace("-", "")
                            .substring(0, 8);
                }
                // 生成traceId
                // 放入MDC,作用是作为日志的标记,可以在后续的日志打印中判断,服务是否是由同一个线程来访问的
                MDC.put("traceId", traceId);
                putByThisFilter = true;
            }
            chain.doFilter(request, response);
        } finally {
            // 只清理本过滤器写入的 key，避免误删 Sleuth 等其他组件写入的 MDC 内容。
            if (putByThisFilter) {
                MDC.remove("traceId");
            }
        }
    }
}