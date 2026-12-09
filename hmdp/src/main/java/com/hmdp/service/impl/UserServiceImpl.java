package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.PasswordEncoder;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.hmdp.Constant.RedisConstant.*;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    @Autowired
    private StringRedisTemplate redisTemplate;
    @Override
    public Result sendcode(String phone, HttpSession session) {
        //校验
        if(RegexUtils.isPhoneInvalid(phone))
            return Result.fail("手机号格式错误");
        //生成验证码
        String code = RandomUtil.randomNumbers(6);
        //保存验证码,手机号
        redisTemplate.opsForValue().set(LOGIN_PHONE_KEY+phone,code,5, TimeUnit.MINUTES);
        log.debug("发送验证码成功：{}",code);
        return Result.ok();
    }

    @Override
    public Result login(LoginFormDTO loginForm, HttpSession session) {
        String phone = loginForm.getPhone();
        String code = loginForm.getCode();
//        if(!(phone.equals(session.getAttribute("phone").toString())&&
//                code.equals(session.getAttribute("code").toString())))
//        {
//            return Result.fail("验证码错误");
//        }
        String rightCode=redisTemplate.opsForValue().get(LOGIN_PHONE_KEY + phone);
        //修正:原为 && ,导致验证码非空时恒不拦截(任意验证码可登录)、为空时 NPE,应为 ||
        if (rightCode==null||!rightCode.equals(code))
            return Result.fail("验证码错误");
        User user = query().eq("phone", phone).one();
        if(user==null){
            user=createUser(phone);
        }
        else {
            log.debug("用户已存在：{}",user);
        }
        UserDTO userDTO = BeanUtil.copyProperties(user,UserDTO.class);
        String token = UUID.randomUUID().toString(true);
        //由于使用的是String的序列化.所以要求存入的值的数据类型皆为字符串
        redisTemplate.opsForHash().putAll(LOGIN_TOKEN_KEY+token,BeanUtil.beanToMap(userDTO,
                new HashMap<>(),CopyOptions.create().setIgnoreNullValue(true)
                        .setFieldValueEditor((s, o) -> o.toString())));
        redisTemplate.expire(LOGIN_TOKEN_KEY+token,30,TimeUnit.MINUTES);
        session.setAttribute("user",userDTO);
        return Result.ok(token);
    }

    @Override
    public Result sign() {
        LocalDateTime now = LocalDateTime.now();
        String date = now.format(DateTimeFormatter.ofPattern(":yyyy:MM"));
        int dayOfMonth = now.getDayOfMonth();
        Long userId = UserHolder.getUser().getId();
        String key =SIGN_USER_KEY+userId+date;
        redisTemplate.opsForValue().setBit(key,dayOfMonth-1,true);
        return Result.ok();
    }

    @Override
    public Result signCount() {
        LocalDateTime now = LocalDateTime.now();
        String date = now.format(DateTimeFormatter.ofPattern(":yyyy:MM"));
        int dayOfMonth = now.getDayOfMonth();
        Long userId = UserHolder.getUser().getId();
        String key =SIGN_USER_KEY+userId+date;
        //从第0个开始,查找dayOfMonth个bit,无符号查找
        List<Long> list = redisTemplate.opsForValue().bitField(key,
                BitFieldSubCommands.create().
                        get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth)).valueAt(0));
        if (list==null|| list.isEmpty())
            return Result.ok(0);
        Integer number= list.get(0).intValue();
        int signCount = 0;
        //修正:原把右移写在 if 内,最低位为 0 时 number 不变,导致死循环
        while (number != 0) {
            if ((number & 1) == 0) {
                break;          // 遇到未签到的那天即停止,只统计连续天数
            }
            signCount++;
            number >>>= 1;
        }
        return Result.ok(signCount);
    }

    private User createUser(String phone) {
        User user = new User();
        user.setPhone(phone);
        //自动生成昵称
        user.setNickName(RandomUtil.randomString(7));
        save(user);
        return user;
    }
}
