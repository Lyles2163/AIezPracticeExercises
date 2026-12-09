package org.leon.practicemodule.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.practicemodule.pojo.vo.UserActivityVO;
import org.leon.practicemodule.service.UserActivityService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人学习统计接口（GitHub 风格刷题热力图 + 学习时长 + 连续打卡总览）。
 * 身份只从网关注入的 X-User-Name 换取，绝不接受参数传 userId。
 */
@RestController
@RequestMapping("/practice/stats")
public class PracticeStatsController {

    private final UserActivityService userActivityService;
    private final UserIdentityService userIdentityService;

    public PracticeStatsController(UserActivityService userActivityService,
                                   UserIdentityService userIdentityService) {
        this.userActivityService = userActivityService;
        this.userIdentityService = userIdentityService;
    }

    @GetMapping("/activity")
    public Result<UserActivityVO> activity(@RequestHeader("X-User-Name") String userName,
                                           @RequestParam(required = false) Integer year) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(userActivityService.getUserActivity(userId, year));
    }
}
