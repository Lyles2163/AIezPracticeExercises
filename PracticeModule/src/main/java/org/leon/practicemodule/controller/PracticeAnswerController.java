package org.leon.practicemodule.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.pojo.AnswerSubmitReq;
import org.leon.practicemodule.pojo.PracticeResetReq;
import org.leon.practicemodule.pojo.SelfJudgeReq;
import org.leon.practicemodule.pojo.vo.AnswerSubmitVO;
import org.leon.practicemodule.pojo.vo.PracticeResetVO;
import org.leon.practicemodule.pojo.vo.SelfJudgeVO;
import org.leon.practicemodule.service.AnswerService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 作答接口。身份优先使用网关注入的可信 {@code X-User-Id}，缺失时回退 {@code X-User-Name}——
 * 请求体/参数里的任何 userId 都不看。
 */
@RestController
@RequestMapping("/practice/answer")
public class PracticeAnswerController {

    private final AnswerService answerService;
    private final UserIdentityService userIdentityService;

    public PracticeAnswerController(AnswerService answerService,
                                    UserIdentityService userIdentityService) {
        this.answerService = answerService;
        this.userIdentityService = userIdentityService;
    }

    @LogBiz(value = "提交作答", type = "PRACTICE_SUBMIT")
    @PostMapping("/submit")
    public Result<AnswerSubmitVO> submit(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestHeader(value = "X-User-Name", required = false) String userName,
            @RequestBody AnswerSubmitReq req) {
        Long userId = resolveUserId(headerUserId, userName);
        return Result.success(answerService.submit(userId, req));
    }

    Result<AnswerSubmitVO> submit(String userName, AnswerSubmitReq req) {
        return submit(null, userName, req);
    }

    @PostMapping("/self-judge")
    public Result<SelfJudgeVO> selfJudge(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestHeader(value = "X-User-Name", required = false) String userName,
            @RequestBody SelfJudgeReq req) {
        Long userId = resolveUserId(headerUserId, userName);
        return Result.success(answerService.selfJudge(userId, req));
    }

    Result<SelfJudgeVO> selfJudge(String userName, SelfJudgeReq req) {
        return selfJudge(null, userName, req);
    }

    @LogBiz(value = "重置刷题进度", type = "PRACTICE_RESET")
    @PostMapping("/reset")
    public Result<PracticeResetVO> reset(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestHeader(value = "X-User-Name", required = false) String userName,
            @RequestBody(required = false) PracticeResetReq req) {
        Long userId = resolveUserId(headerUserId, userName);
        return Result.success(answerService.resetSubjectProgress(userId, req));
    }

    Result<PracticeResetVO> reset(String userName, PracticeResetReq req) {
        return reset(null, userName, req);
    }

    private Long resolveUserId(Long headerUserId, String userName) {
        if (headerUserId != null) {
            return userIdentityService.resolveUserIdFromHeader(headerUserId);
        }
        return userIdentityService.resolveUserId(userName);
    }
}
