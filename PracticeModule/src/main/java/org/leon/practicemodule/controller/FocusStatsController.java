package org.leon.practicemodule.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.pojo.vo.FocusStatsVOs;
import org.leon.practicemodule.service.FocusStatsService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人中心「专注时长分布」统计接口（复走 /practice/** 网关 JWT 链路）：
 * - GET  /practice/stats/focus/distribution?rangeType=day|week|month|custom&date=...
 * - POST /practice/stats/focus/sessions
 * - DELETE /practice/stats/focus/sessions/{sessionId}
 */
@RestController
@RequestMapping("/practice/stats/focus")
public class FocusStatsController {

    private final UserIdentityService userIdentityService;
    private final FocusStatsService focusStatsService;

    public FocusStatsController(UserIdentityService userIdentityService,
                                FocusStatsService focusStatsService) {
        this.userIdentityService = userIdentityService;
        this.focusStatsService = focusStatsService;
    }

    @GetMapping("/distribution")
    public Result<FocusStatsVOs.FocusDistributionVO> distribution(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam(defaultValue = "day") String rangeType,
            @RequestParam(required = false) String date,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(focusStatsService.getDistribution(userId, rangeType, date, startDate, endDate));
    }

    @LogBiz(value = "记录个人专注时长", type = "FOCUS_SESSION_CREATE")
    @PostMapping("/sessions")
    public Result<FocusStatsVOs.FocusRecordVO> createSession(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody FocusStatsVOs.CreateFocusSessionReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(focusStatsService.createFocusSession(userId, req));
    }

    @LogBiz(value = "删除个人专注记录", type = "FOCUS_SESSION_DELETE")
    @DeleteMapping("/sessions/{sessionId}")
    public Result<Void> deleteSession(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long sessionId) {
        Long userId = userIdentityService.resolveUserId(userName);
        focusStatsService.deleteFocusSession(userId, sessionId);
        return Result.success(null);
    }
}
