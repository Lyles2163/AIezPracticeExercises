package org.leon.practicemodule.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.pojo.BatchDeleteSubjectsReq;
import org.leon.practicemodule.pojo.vo.SubjectDeleteVOs;
import org.leon.practicemodule.pojo.vo.SubjectItemVO;
import org.leon.practicemodule.service.SubjectDeletionService;
import org.leon.practicemodule.service.SubjectService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/practice/subject")
public class PracticeSubjectController {

    private final SubjectService subjectService;
    private final SubjectDeletionService subjectDeletionService;
    private final UserIdentityService userIdentityService;

    public PracticeSubjectController(SubjectService subjectService,
                                     UserIdentityService userIdentityService) {
        this(subjectService, null, userIdentityService);
    }

    @Autowired
    public PracticeSubjectController(SubjectService subjectService,
                                     SubjectDeletionService subjectDeletionService,
                                     UserIdentityService userIdentityService) {
        this.subjectService = subjectService;
        this.subjectDeletionService = subjectDeletionService;
        this.userIdentityService = userIdentityService;
    }

    /**
     * 题库入口页的科目卡片列表。
     * userId 只从 X-User-Name 换取，绝不接受请求参数——那是越权入口。
     */
    @GetMapping("/list")
    public Result<List<SubjectItemVO>> list(@RequestHeader("X-User-Name") String userName) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(subjectService.listSubjects(userId));
    }

    /**
     * 题库删除与清理管理页列表：普通用户返回全部个人题库（含停用），管理员返回全站全部题库。
     */
    @GetMapping("/manage-list")
    public Result<List<SubjectDeleteVOs.ManageableSubjectVO>> listManageable(
            @RequestHeader("X-User-Name") String userName) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(subjectDeletionService.listManageableSubjects(userId));
    }

    /**
     * 删除单个题库：个人题库归属作者或系统管理员可删除，级联清理题目、套卷与练习记录。
     */
    @LogBiz(value = "删除题库", type = "PRACTICE_SUBJECT_DELETE")
    @DeleteMapping("/{id}")
    public Result<SubjectDeleteVOs.SubjectDeleteResultVO> delete(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean cascade) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(subjectDeletionService.deleteSubject(userId, id, cascade));
    }

    /**
     * 批量删除题库：事务内全量鉴权，原子级联清理关联数据。
     */
    @LogBiz(value = "批量删除题库", type = "PRACTICE_SUBJECT_BATCH_DELETE")
    @PostMapping("/batch-delete")
    public Result<SubjectDeleteVOs.BatchDeleteSubjectsResultVO> batchDelete(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody(required = false) BatchDeleteSubjectsReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        List<Long> ids = req == null ? List.of() : req.getSubjectIds();
        boolean cascade = req != null && req.isCascade();
        return Result.success(subjectDeletionService.batchDeleteSubjects(userId, ids, cascade));
    }
}
