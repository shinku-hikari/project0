package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.ScrollResult;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.service.IBlogService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.hmdp.Constant.RedisConstant.BLOG_LIKE_KEY;
import static com.hmdp.Constant.RedisConstant.FEED_KEY;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {

    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private IUserService userService;
    @Autowired
    private IFollowService followService;
    @Override
    public Result queryBlogById(Long id) {
        Blog blog = getById(id);
        if (blog == null) {
            return Result.fail("笔记不存在！");
        }
        Long userId = UserHolder.getUser().getId();
        blog.setUser(userService.getById(userId));
        blog.setIsLike(isLike(id));
        return Result.ok(blog);
    }

    @Override
    public Result queryBlogLikes(Long id) {
//        return Result.ok(isLike(id));
        return Result.ok();
    }
    public boolean isLike(Long id) {
        String userId = UserHolder.getUser().getId().toString();
        Double result = redisTemplate.opsForZSet().score(BLOG_LIKE_KEY + id, userId);
        if (result!=null){
            return true;
        }
        else {
            return false;
        }
    }

    @Override
    public void updatelike(Long id) {
        String userId = UserHolder.getUser().getId().toString();
        boolean result = isLike( id);
        if (result){
            update().setSql("liked = liked - 1").eq("id", id).update();
            redisTemplate.opsForZSet().remove(BLOG_LIKE_KEY + id, userId);
        }
        else {
            update().setSql("liked = liked + 1").eq("id", id).update();
            redisTemplate.opsForZSet().
                    add(BLOG_LIKE_KEY + id, userId,System.currentTimeMillis());
        }
    }

    @Override
    public List<Blog> queryHotBlog(Integer current) {
        // 根据用户查询
        Page<Blog> page = query()
                .orderByDesc("liked")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Blog> records =page.getRecords();
        // 查询用户
        records.forEach(blog ->{
            Long userId = blog.getUserId();
            User user = userService.getById(userId);
            blog.setName(user.getNickName());
            blog.setIcon(user.getIcon());
            blog.setIsLike(isLike(blog.getId()));
        });
        return records;
    }

    @Override
    public List<Blog> queryMyBlog(Integer current) {
        // 获取登录用户
        UserDTO user = UserHolder.getUser();
        // 根据用户查询
        Page<Blog> page =query()
                .eq("user_id", user.getId()).page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Blog> records = page.getRecords();
        return records;
    }

    @Override
    public Result saveBlog(Blog blog) {
        // 获取登录用户
        UserDTO user = UserHolder.getUser();
        blog.setUserId(user.getId());
        // 保存探店博文
        save(blog);
        List<Follow> follows = followService.query().eq("follow_user_id", user.getId()).list();
        if (follows == null)
            return Result.ok(blog.getId());
        for (Follow follow : follows){
            Long userId = follow.getUserId();
            redisTemplate.opsForZSet().add(FEED_KEY + userId,blog.getId().toString(), System.currentTimeMillis());
        }
        // 返回id
        return Result.ok(blog.getId());
    }

    @Override
    public Result queryBlogOfFollow(Long max, Integer offset) {
        String FeedList = FEED_KEY + UserHolder.getUser().getId();
        Set<ZSetOperations.TypedTuple<String>> typedTuples =
                redisTemplate.opsForZSet().reverseRangeByScoreWithScores(FeedList,0,max, offset,3);
        if (typedTuples==null||typedTuples.isEmpty())
            return Result.ok("查询失败");
        List<Long> ids =new ArrayList<>(typedTuples.size());
        int os=1;
        Long minTime=0L;
        for (ZSetOperations.TypedTuple typedTuple: typedTuples)
        {
            ids.add(Long.valueOf(String.valueOf(typedTuple.getValue())));
            //修正:原取 getValue()(blogId),滚动分页的游标应为 getScore()(发布时间戳)
            Long time = typedTuple.getScore().longValue();
            if (time.equals(minTime))
                os++;
            else {
                minTime = time;
                os=1;
            }
        }
        ScrollResult scrollResult = new ScrollResult();
        scrollResult.setOffset(os);
        scrollResult.setMinTime(minTime);
        String idStr = StrUtil.join(",", ids);
        List<Blog> blogs = query().in("id", ids).last("ORDER BY FIELD(id," + idStr + ")").list();
        for (Blog blog : blogs) {
            // 5.1.查询blog有关的用户
            // 5.2.查询blog是否被点赞
            isLike(blog.getId());
        }
        scrollResult.setList(blogs);
        return Result.ok(scrollResult);
    }
}
