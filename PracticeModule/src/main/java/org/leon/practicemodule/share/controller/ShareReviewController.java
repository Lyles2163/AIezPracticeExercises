package org.leon.practicemodule.share.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.service.UserIdentityService;
import org.leon.practicemodule.share.pojo.ShareRequests;
import org.leon.practicemodule.share.pojo.vo.ShareVOs;
import org.leon.practicemodule.share.service.ShareReviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 统一共享申请与管理员审核中心接口。
 * 复用 /practice/** 网关路由与 X-User-Name 鉴权链路，管理员接口全部经后端角色强校验。
 */
@RestController
@RequestMapping("/practice")
public class ShareReviewController {

    private final ShareReviewService shareReviewService;
    private final UserIdentityService userIdentityService;

    public ShareReviewController(ShareReviewService shareReviewService,
                                 UserIdentityService userIdentityService) {
        this.shareReviewService = shareReviewService;
        this.userIdentityService = userIdentityService;
    }

    // ==================== 作者侧：申请 / 撤回 / 查日志 ====================

    @LogBiz(value = "提交题库或编程题共享申请", type = "PRACTICE_SHARE_SUBMIT")
    @PostMapping("/share/submit")
    public Result<ShareVOs.ShareStatusVO> submitShare(@RequestHeader("X-User-Name") String userName,
                                                      @RequestBody ShareRequests.SubmitShareReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.submitShare(
                userId,
                req == null ? null : req.getResourceType(),
                req == null ? null : req.getResourceId(),
                req == null ? null : req.getNote()));
    }

    @LogBiz(value = "撤回共享申请或取消共享", type = "PRACTICE_SHARE_WITHDRAW")
    @PostMapping("/share/withdraw")
    public Result<ShareVOs.ShareStatusVO> withdrawShare(@RequestHeader("X-User-Name") String userName,
                                                        @RequestBody ShareRequests.WithdrawShareReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.withdrawShare(
                userId,
                req == null ? null : req.getResourceType(),
                req == null ? null : req.getResourceId()));
    }

    @GetMapping("/share/logs")
    public Result<List<ShareVOs.ShareReviewLogVO>> listLogs(@RequestHeader("X-User-Name") String userName,
                                                            @RequestParam String resourceType,
                                                            @RequestParam Long resourceId) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.listLogs(userId, resourceType, resourceId));
    }

    // ==================== 管理员审核中心 ====================

    @GetMapping("/admin/share/summary")
    public Result<ShareVOs.ShareReviewSummaryVO> adminSummary(@RequestHeader("X-User-Name") String userName) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.getAdminSummary(userId));
    }

    @GetMapping("/admin/share/requests")
    public Result<PageVO<ShareVOs.ShareRequestItemVO>> adminRequests(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam(required = false, defaultValue = "PENDING") String status,
            @RequestParam(required = false, defaultValue = "ALL") String resourceType,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long pageNum,
            @RequestParam(required = false) Long pageSize) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.pageAdminRequests(
                userId, status, resourceType, keyword, pageNum, pageSize));
    }

    @GetMapping("/admin/share/requests/{resourceType}/{resourceId}")
    public Result<ShareVOs.ShareRequestDetailVO> adminRequestDetail(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable String resourceType,
            @PathVariable Long resourceId,
            @RequestParam(required = false) Long questionPage,
            @RequestParam(required = false) Long questionPageSize) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.getAdminRequestDetail(
                userId, resourceType, resourceId, questionPage, questionPageSize));
    }

    @LogBiz(value = "管理员审核通过共享申请", type = "PRACTICE_SHARE_APPROVE")
    @PostMapping("/admin/share/approve")
    public Result<ShareVOs.ShareStatusVO> approve(@RequestHeader("X-User-Name") String userName,
                                                  @RequestBody ShareRequests.AdminReviewDecisionReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.approve(
                userId,
                req == null ? null : req.getResourceType(),
                req == null ? null : req.getResourceId(),
                req == null ? null : req.getNote()));
    }

    @LogBiz(value = "管理员驳回共享申请", type = "PRACTICE_SHARE_REJECT")
    @PostMapping("/admin/share/reject")
    public Result<ShareVOs.ShareStatusVO> reject(@RequestHeader("X-User-Name") String userName,
                                                 @RequestBody ShareRequests.AdminReviewDecisionReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.reject(
                userId,
                req == null ? null : req.getResourceType(),
                req == null ? null : req.getResourceId(),
                req == null ? null : req.getNote()));
    }

    @LogBiz(value = "管理员强制下架已共享内容", type = "PRACTICE_SHARE_FORCE_UNSHARE")
    @PostMapping("/admin/share/force-unshare")
    public Result<ShareVOs.ShareStatusVO> forceUnshare(@RequestHeader("X-User-Name") String userName,
                                                       @RequestBody ShareRequests.AdminReviewDecisionReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(shareReviewService.forceUnshare(
                userId,
                req == null ? null : req.getResourceType(),
                req == null ? null : req.getResourceId(),
                req == null ? null : req.getNote()));
    }
}
