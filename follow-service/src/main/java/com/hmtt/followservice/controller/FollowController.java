package com.hmtt.followservice.controller;



import com.hmtt.commonservice.dto.Result;
import com.hmtt.followservice.service.IFollowService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@RestController
@RequestMapping("/follow")
public class FollowController {
    @Autowired
    private IFollowService followService;
    @GetMapping("or/not/{id}")
    public Result followOrNotById(@PathVariable("id") Long userId) {
        return followService.followOrNotById(userId);
    }
    @PutMapping("{id}/{isFollow}")
    public Result followById(@PathVariable("id") Long userId, @PathVariable("isFollow") Boolean isFollow) {
        return followService.followById(userId, isFollow);
    }
    @GetMapping("common/{id}")
    public Result commonFollow(@PathVariable("id") Long id) {
        return followService.commonFollow(id);
    }
}
