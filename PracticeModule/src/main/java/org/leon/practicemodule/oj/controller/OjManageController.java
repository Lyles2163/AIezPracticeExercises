package org.leon.practicemodule.oj.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.oj.parse.OjTemplateGenerator;
import org.leon.practicemodule.oj.pojo.OjManageRequests;
import org.leon.practicemodule.oj.pojo.vo.OjManageVOs;
import org.leon.practicemodule.oj.service.OjManageService;
import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 个人编程题导入与管理接口（/practice/my/oj/**）。
 */
@RestController
@RequestMapping("/practice/my/oj")
public class OjManageController {

    private final OjManageService ojManageService;
    private final UserIdentityService userIdentityService;

    public OjManageController(OjManageService ojManageService,
                              UserIdentityService userIdentityService) {
        this.ojManageService = ojManageService;
        this.userIdentityService = userIdentityService;
    }

    @GetMapping("/problems")
    public Result<PageVO<OjManageVOs.MyOjProblemItemVO>> pageMyProblems(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam(required = false) Integer difficulty,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String shareStatus,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long pageNum,
            @RequestParam(required = false) Long pageSize) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(ojManageService.pageMyProblems(
                userId, difficulty, status, shareStatus, keyword, pageNum, pageSize));
    }

    @GetMapping("/problems/{id}")
    public Result<OjManageVOs.MyOjProblemDetailVO> getMyProblem(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long id) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(ojManageService.getMyProblemDetail(userId, id));
    }

    @LogBiz(value = "新建个人编程题", type = "OJ_PROBLEM_CREATE")
    @PostMapping("/problems")
    public Result<OjManageVOs.MyOjProblemDetailVO> createProblem(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody OjManageRequests.SaveOjProblemReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(ojManageService.createProblem(userId, req));
    }

    @LogBiz(value = "编辑个人编程题", type = "OJ_PROBLEM_UPDATE")
    @PutMapping("/problems/{id}")
    public Result<OjManageVOs.MyOjProblemDetailVO> updateProblem(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long id,
            @RequestBody OjManageRequests.SaveOjProblemReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(ojManageService.updateProblem(userId, id, req));
    }

    @LogBiz(value = "删除个人编程题", type = "OJ_PROBLEM_DELETE")
    @DeleteMapping("/problems/{id}")
    public Result<Void> deleteProblem(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long id) {
        Long userId = userIdentityService.resolveUserId(userName);
        ojManageService.deleteProblem(userId, id);
        return Result.success(null);
    }

    @LogBiz(value = "批量导入个人编程题", type = "OJ_PROBLEM_BATCH_CREATE")
    @PostMapping("/problems/batch")
    public Result<OjManageVOs.BatchOjCreateResultVO> batchCreateProblems(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody OjManageRequests.BatchCreateOjProblemsReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(ojManageService.batchCreateProblems(userId, req));
    }

    @LogBiz(value = "上传模板导入编程题", type = "OJ_DOC_IMPORT")
    @PostMapping(value = "/import/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<OjManageVOs.OjImportResultVO> uploadTemplate(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam("file") MultipartFile file) {
        Long userId = userIdentityService.resolveUserId(userName);
        if (file == null || file.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请先选择要上传的编程题模板文件");
        }
        try {
            return Result.success(ojManageService.importFromFile(
                    userId, file.getBytes(), file.getOriginalFilename()));
        } catch (IOException e) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "读取上传文件失败");
        }
    }

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> downloadTemplate(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam(defaultValue = "json") String format) {
        userIdentityService.resolveUserId(userName);
        OjTemplateGenerator.TemplateFile tpl = ojManageService.generateTemplate(format);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(tpl.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(tpl.fileName(), StandardCharsets.UTF_8)
                .build());
        return ResponseEntity.ok().headers(headers).body(tpl.bytes());
    }
}
