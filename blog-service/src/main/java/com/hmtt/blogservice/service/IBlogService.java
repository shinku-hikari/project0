package com.hmtt.blogservice.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmtt.commonservice.dto.Result;
import com.hmtt.blogservice.entity.Blog;

import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IBlogService extends IService<Blog> {

    Result queryBlogById(Long id);

    Result queryBlogLikes(Long id);

    void updatelike(Long id);

    List<Blog> queryHotBlog(Integer current);

    List<Blog> queryMyBlog(Integer current);

    Result saveBlog(Blog blog);

    Result queryBlogOfFollow(Long max, Integer offset);
}
