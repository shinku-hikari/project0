package com.hmtt.followservice.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmtt.commonservice.entity.Follow;
import com.hmtt.commonservice.dto.Result;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IFollowService extends IService<Follow> {

    Result followOrNotById(Long followId);

    Result followById(Long userId, Boolean isFollow);

    Result commonFollow(Long id);
}
