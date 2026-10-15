package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IFollowService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IUserService;
import com.hmdp.utils.UserHolder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.hmdp.Constant.RedisConstant.FOLLOW_KEY;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    //查询是否关注
    @Autowired
    private IUserService userService;
    @Override
    public Result followOrNotById(Long userId) {
        Follow follow = query().eq("user_id", UserHolder.getUser().getId())
                .eq("follow_user_id", userId).one();
        if (follow == null)
        return Result.ok(false);
        return Result.ok(true);
    }
    //根据id关注或取关
    @Override
    public Result followById(Long userId, Boolean isFollow) {
        if (isFollow){
            Follow follow = new Follow();
            follow.setUserId(UserHolder.getUser().getId());
            follow.setFollowUserId(userId);
            stringRedisTemplate.opsForSet().
                    add(FOLLOW_KEY + UserHolder.getUser().getId(), userId.toString());
            save(follow);
        }
        else {
            remove(new LambdaQueryWrapper<Follow>()
                    .eq(Follow::getUserId, UserHolder.getUser().getId())
                    .eq(Follow::getFollowUserId, userId)
            );
            stringRedisTemplate.opsForSet().remove(FOLLOW_KEY + UserHolder.getUser().getId(), userId.toString());
        }
        return Result.ok();
    }

    //共同关注
    @Override
    public Result commonFollow(Long id) {
        Long userId = UserHolder.getUser().getId();
        String userKey = FOLLOW_KEY + userId;
        String targetKey = FOLLOW_KEY + id;
        Set<String> intersect = stringRedisTemplate.opsForSet().intersect(userKey, targetKey);
        List<Long> ids = intersect.stream().map(Long::valueOf).collect(Collectors.toList());
        if (ids.isEmpty())
            return Result.ok();
        List<User> users = userService.listByIds(ids);
        return Result.ok(users);
    }
}
