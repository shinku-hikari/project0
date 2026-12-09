package com.heima.common.interceptors;

import com.heima.common.utils.UserContext;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

@Component
public class userInfoInterceptor implements HandlerInterceptor {

    //检验登陆状态,将带有user-info的请求添加入线程池中   大概是
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String header = request.getHeader("user-info");
        if (header != null) {
            UserContext.setUser(Long.valueOf(header));
        }
        return true;
    }

    //将用户移出线程池
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        UserContext.removeUser();
    }

}
