package com.heima.gateway.fliters;


import cn.hutool.core.text.AntPathMatcher;
import com.heima.gateway.config.AuthProperties;
import com.heima.gateway.utils.JwtTool;
import com.heima.common.exception.UnauthorizedException;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

//@Component 让 Spring 扫描并管理这个 Bean，Gateway 会自动收集符合条件的 GlobalFilter Bean 并参与过滤器链
@Component
@RequiredArgsConstructor
public class autoGlobalFilter implements GlobalFilter, Ordered {
    private final JwtTool jwtTool;
    private final AuthProperties authProperties;
    private final AntPathMatcher antPathMatcher=new AntPathMatcher();//支持 Ant 风格路径匹配


//    校验请求是否携带合法authorization头,若携带则将其转为user-info并以头形式传递
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if(isExclude(request.getPath().toString())){
            // 路径为允许路径,无需拦截，直接放行
            return chain.filter(exchange);
        }
        HttpHeaders headers = request.getHeaders();
        String token = headers.getFirst("authorization");
        Long userId=null;
        try {
            userId = jwtTool.parseToken(token);//解析头,判断是否登陆
        }
        catch (UnauthorizedException e){
            // 如果无效，拦截,并设置状态码
            ServerHttpResponse response = exchange.getResponse();
            response.setRawStatusCode(401);
            return response.setComplete();
        }
        String userInfo = userId.toString();

        // 往 Gateway 后面转发的请求里塞一个请求头,表示登陆用户的信息。
        ServerWebExchange ex = exchange.mutate().request
        (b -> b.header("user-info", userInfo)).build();
        return chain.filter(ex);
    }

    //设置优先级,保证次序在最后之前执行
    @Override
    public int getOrder() {
        return 0;
    }
    private boolean isExclude(String antPath) {
        for (String pathPattern : authProperties.getExcludePaths()) {
            if(antPathMatcher.match(pathPattern, antPath)){
                return true;
            }
        }
        return false;
    }
}
