package com.hmtt.commonservice.utils;

import cn.hutool.core.bean.BeanUtil;

import com.hmtt.commonservice.dto.UserDTO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.HandlerInterceptor;


import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.hmtt.commonservice.Constant.RedisConstant.LOGIN_TOKEN_KEY;


public class RefreshTokenInterceptor implements HandlerInterceptor {
    private StringRedisTemplate redisTemplate;

    public RefreshTokenInterceptor(StringRedisTemplate redisTemplate){
        this.redisTemplate=redisTemplate;
    }
    //TODO 做完了但是有点难
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String token = request.getHeader("authorization");
        if (token==null)
        {
            return true;
        }
        token=LOGIN_TOKEN_KEY+token;
        Map<Object, Object> user = redisTemplate.opsForHash().entries(token);
        if (user==null)
        {
            return true;
        }
        UserDTO User = BeanUtil.fillBeanWithMap(user, new UserDTO(), false);
        //更新访问时间
        redisTemplate.expire(token,30, TimeUnit.MINUTES);
        UserHolder.saveUser(User);
        return HandlerInterceptor.super.preHandle(request, response, handler);
    }
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        UserHolder.removeUser();
    }
}
