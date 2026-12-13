package org.leon.aimodule.questionimport;

import jakarta.servlet.http.HttpServletResponse;
import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

/**
 * AI 智能导题接口（复走网关 /ai/** 路由与 X-User-Name 身份注入）。
 *
 * <ul>
 *   <li>GET  /ai/question-import/subjects             — 通过刷题模块 MCP 查询当前用户的个人题库科目</li>
 *   <li>POST /ai/question-import/jobs                 — 上传大文档并启动异步分片识别任务（支持全部提取与边抽边入库）</li>
 *   <li>GET  /ai/question-import/jobs/{jobId}/stream  — 订阅分片识别 SSE 实时进度与增量题目流</li>
 *   <li>GET  /ai/question-import/jobs/{jobId}         — 查询任务进度快照（断线重连兜底）</li>
 *   <li>POST /ai/question-import/jobs/{jobId}/cancel  — 取消运行中的分片识别任务（保留已入库分片）</li>
 *   <li>POST /ai/question-import/extract              — 兼容旧版同步单轮提取接口</li>
 *   <li>POST /ai/question-import/commit               — 通过刷题模块 MCP 工具分批落库到个人题库（最多 2000 题）</li>
 * </ul>
 */
@RestController
@RequestMapping("/ai/question-import")
public class AiQuestionImportController {

    private final AiQuestionImportService service;
    private final QuestionImportJobManager jobManager;
    private final AiOjImportService ojImportService;

    public AiQuestionImportController(AiQuestionImportService service,
                                      QuestionImportJobManager jobManager) {
        this(service, jobManager, null);
    }

    @Autowired
    public AiQuestionImportController(AiQuestionImportService service,
                                      QuestionImportJobManager jobManager,
                                      AiOjImportService ojImportService) {
        this.service = service;
        this.jobManager = jobManager;
        this.ojImportService = ojImportService;
    }

    @GetMapping("/subjects")
    public Result<QuestionImportDtos.SubjectsResponse> listSubjects(
            @RequestHeader("X-User-Name") String userName) {
        return Result.success(service.listSubjects(userName));
    }

    @PostMapping(value = "/parse-text", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<QuestionImportDtos.ParsedFileTextResponse> parseText(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam("file") MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new QuestionImportException("请先选择要上传的文件");
        }
        return Result.success(service.parseFileText(userName, file.getBytes(), file.getOriginalFilename()));
    }

    @LogBiz(value = "AI大文档分片识别任务", type = "AI_QUESTION_IMPORT_JOB")
    @PostMapping(value = "/jobs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<QuestionImportDtos.CreateJobResponse> createJob(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String modelKey,
            @RequestParam(required = false) Integer maxQuestions,
            @RequestParam(required = false) String instruction,
            @RequestParam(defaultValue = "false") boolean autoCommit,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) String newSubjectName) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new QuestionImportException("请先选择要上传的文件");
        }
        return Result.success(jobManager.createJob(
                userName, file.getBytes(), file.getOriginalFilename(),
                modelKey, maxQuestions, instruction, autoCommit, subjectId, newSubjectName));
    }

    @GetMapping(value = "/jobs/{jobId}/stream",
            produces = {MediaType.TEXT_EVENT_STREAM_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public SseEmitter streamJob(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable String jobId,
            HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return jobManager.subscribe(userName, jobId);
    }

    @GetMapping("/jobs/{jobId}")
    public Result<QuestionImportDtos.JobSnapshotResponse> getJobSnapshot(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable String jobId) {
        return Result.success(jobManager.getSnapshot(userName, jobId));
    }

    @PostMapping("/jobs/{jobId}/cancel")
    public Result<QuestionImportDtos.CancelJobResponse> cancelJob(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable String jobId) {
        return Result.success(jobManager.cancelJob(userName, jobId));
    }

    @LogBiz(value = "AI文档识别题目", type = "AI_QUESTION_EXTRACT")
    @PostMapping(value = "/extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<QuestionImportDtos.ExtractResponse> extract(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String modelKey,
            @RequestParam(required = false) Integer maxQuestions,
            @RequestParam(required = false) String instruction) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new QuestionImportException("请先选择要上传的文件");
        }
        return Result.success(service.extractFromFile(
                userName, file.getBytes(), file.getOriginalFilename(), modelKey, maxQuestions, instruction));
    }

    @LogBiz(value = "AI通过MCP写入个人题库", type = "AI_QUESTION_MCP_COMMIT")
    @PostMapping("/commit")
    public Result<QuestionImportDtos.CommitResponse> commit(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody QuestionImportDtos.CommitRequest req) {
        return Result.success(service.commitQuestions(userName, req));
    }

    @LogBiz(value = "AI文档识别编程题", type = "AI_OJ_EXTRACT")
    @PostMapping(value = "/oj/extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<QuestionImportDtos.ExtractOjResponse> extractOj(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String modelKey,
            @RequestParam(required = false) Integer maxProblems,
            @RequestParam(required = false) String instruction) throws IOException {
        if (ojImportService == null) {
            throw new QuestionImportException("AI 编程题提取服务未启用");
        }
        if (file == null || file.isEmpty()) {
            throw new QuestionImportException("请先选择要上传的编程题文档");
        }
        return Result.success(ojImportService.extractOjFromFile(
                userName, file.getBytes(), file.getOriginalFilename(), modelKey, maxProblems, instruction));
    }

    @LogBiz(value = "AI通过MCP写入个人编程题", type = "AI_OJ_MCP_COMMIT")
    @PostMapping("/oj/commit")
    public Result<QuestionImportDtos.CommitOjResponse> commitOj(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody QuestionImportDtos.CommitOjRequest req) {
        if (ojImportService == null) {
            throw new QuestionImportException("AI 编程题入库服务未启用");
        }
        return Result.success(ojImportService.commitOjProblems(userName, req));
    }
}
