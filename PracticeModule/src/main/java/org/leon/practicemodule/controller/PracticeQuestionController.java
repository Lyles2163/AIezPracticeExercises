package org.leon.practicemodule.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.pojo.vo.QuestionBatchItemVO;
import org.leon.practicemodule.pojo.vo.QuestionCurrentVO;
import org.leon.practicemodule.pojo.vo.QuestionItemVO;
import org.leon.practicemodule.pojo.vo.QuestionStudyVO;
import org.leon.practicemodule.service.QuestionReadService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 题库读接口。
 * 身份优先使用网关注入的可信 {@code X-User-Id}（零 Redis/DB 查身份），缺失时回退 {@code X-User-Name}；
 * query 里的任何 userId 一概不看。subjectId 是必填 query：缺参数由 PracticeExceptionHandler 统一转 40000。
 */
@RestController
@RequestMapping("/practice/question")
public class PracticeQuestionController {

    private final QuestionReadService questionReadService;
    private final UserIdentityService userIdentityService;

    public PracticeQuestionController(QuestionReadService questionReadService,
                                      UserIdentityService userIdentityService) {
        this.questionReadService = questionReadService;
        this.userIdentityService = userIdentityService;
    }

    @GetMapping("/page")
    public Result<PageVO<QuestionItemVO>> page(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestHeader(value = "X-User-Name", required = false) String userName,
            @RequestParam Long subjectId,
            @RequestParam(required = false) Long pageNum,
            @RequestParam(required = false) Long pageSize) {
        Long userId = resolveUserId(headerUserId, userName);
        return Result.success(questionReadService.page(userId, subjectId, pageNum, pageSize));
    }

    /** 兼容既有控制器单测的四参直调入口 */
    Result<PageVO<QuestionItemVO>> page(String userName, Long subjectId, Long pageNum, Long pageSize) {
        return page(null, userName, subjectId, pageNum, pageSize);
    }

    /**
     * 按科目批量拉取完整脱敏题目（默认 50 题、上限 100 题，绝不含标准答案与解析）。
     * 供前端进入科目后一次拉取一批缓存在本地，实现 0ms 瞬切上下题。
     */
    @GetMapping("/batch")
    public Result<PageVO<QuestionBatchItemVO>> batch(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestHeader(value = "X-User-Name", required = false) String userName,
            @RequestParam Long subjectId,
            @RequestParam(required = false) Long pageNum,
            @RequestParam(required = false) Long pageSize) {
        Long userId = resolveUserId(headerUserId, userName);
        return Result.success(questionReadService.batch(userId, subjectId, pageNum, pageSize));
    }

    /**
     * 背题/翻卡模式分页取题：返回题干、选项、标准答案与解析，不修改任何作答记录或统计。
     */
    @GetMapping("/study")
    public Result<PageVO<QuestionStudyVO>> study(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestHeader(value = "X-User-Name", required = false) String userName,
            @RequestParam Long subjectId,
            @RequestParam(required = false) Long pageNum,
            @RequestParam(required = false) Long pageSize) {
        Long userId = resolveUserId(headerUserId, userName);
        return Result.success(questionReadService.studyPage(userId, subjectId, pageNum, pageSize));
    }

    /**
     * 取题。三种入参组合都是浏览器可直打的 GET（刷完一题点"下一题"就是这条）：
     * ?subjectId=1&mode=1 顺序断点、?subjectId=1&mode=3 智能练习、?questionId=5 指定题。
     */
    @GetMapping("/current")
    public Result<QuestionCurrentVO> current(
            @RequestHeader(value = "X-User-Id", required = false) Long headerUserId,
            @RequestHeader(value = "X-User-Name", required = false) String userName,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Integer mode,
            @RequestParam(required = false) Long questionId) {
        Long userId = resolveUserId(headerUserId, userName);
        return Result.success(questionReadService.current(userId, subjectId, mode, questionId));
    }

    /** 兼容既有控制器单测的四参直调入口 */
    Result<QuestionCurrentVO> current(String userName, Long subjectId, Integer mode, Long questionId) {
        return current(null, userName, subjectId, mode, questionId);
    }

    private Long resolveUserId(Long headerUserId, String userName) {
        if (headerUserId != null) {
            return userIdentityService.resolveUserIdFromHeader(headerUserId);
        }
        return userIdentityService.resolveUserId(userName);
    }
}
