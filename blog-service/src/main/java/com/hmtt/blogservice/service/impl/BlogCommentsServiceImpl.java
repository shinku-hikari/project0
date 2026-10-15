package com.hmtt.blogservice.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;

import com.hmtt.blogservice.mapper.BlogCommentsMapper;
import com.hmtt.blogservice.service.IBlogCommentsService;
import org.springframework.stereotype.Service;
import com.hmtt.blogservice.entity.BlogComments;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class BlogCommentsServiceImpl extends ServiceImpl<BlogCommentsMapper, BlogComments> implements IBlogCommentsService {

}
