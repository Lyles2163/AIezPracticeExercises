package org.leon.practicemodule.mcp_server;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.leon.practicemodule.manage.pojo.ManageRequests;
import org.leon.practicemodule.manage.pojo.vo.ManageVOs;
import org.leon.practicemodule.manage.service.PracticeManageService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 刷题模块 MCP 工具集：通过 Spring AI MCP Server 对外暴露个人题库的查询、建科与批量入库能力。
 *
 * <p>安全边界：所有写操作均经 {@link UserIdentityService#resolveUserId(String)} 解析用户并委派给
 * {@link PracticeManageService}，严禁写入公共题库（owner_id = 1）。
 */
@Slf4j
@Service
public class PracticeQuestionBankMcpTools {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final PracticeManageService manageService;
    private final UserIdentityService userIdentityService;

    public PracticeQuestionBankMcpTools(PracticeManageService manageService,
                                        UserIdentityService userIdentityService) {
        this.manageService = manageService;
        this.userIdentityService = userIdentityService;
    }

    @Tool(name = "listPersonalSubjects",
            description = "查询指定用户的个人题库科目列表（仅个人私有科目，不包含公共题库）")
    public String listPersonalSubjects(
            @ToolParam(description = "当前登录用户名（来自网关 X-User-Name）") String userName) {
        try {
            Long userId = userIdentityService.resolveUserId(userName);
            List<ManageVOs.MySubjectVO> subjects = manageService.listMySubjects(userId);
            return writeOk(Map.of("subjects", subjects));
        } catch (Exception e) {
            log.warn("[practice-mcp] listPersonalSubjects 失败: userName={} msg={}", userName, e.getMessage());
            return writeError(e.getMessage());
        }
    }

    @Tool(name = "createPersonalSubject",
            description = "为指定用户新建个人题库科目，返回新建后的科目信息")
    public String createPersonalSubject(
            @ToolParam(description = "当前登录用户名（来自网关 X-User-Name）") String userName,
            @ToolParam(description = "科目名称（最多 64 字）") String name,
            @ToolParam(description = "科目简介，可为空") String description) {
        try {
            Long userId = userIdentityService.resolveUserId(userName);
            ManageRequests.SubjectSaveReq req = new ManageRequests.SubjectSaveReq();
            req.setName(name);
            req.setIcon("sparkles");
            req.setDescription(description);
            ManageVOs.MySubjectVO created = manageService.createSubject(userId, req);
            return writeOk(Map.of("subject", created));
        } catch (Exception e) {
            log.warn("[practice-mcp] createPersonalSubject 失败: userName={} name={} msg={}",
                    userName, name, e.getMessage());
            return writeError(e.getMessage());
        }
    }

    @Tool(name = "importPersonalQuestions",
            description = "将 AI 从文档中提取的题目批量写入指定用户的个人题库数据库（自动校验题型、选项与答案 JSON，支持新建或追加导入批次）")
    public String importPersonalQuestions(
            @ToolParam(description = "当前登录用户名（来自网关 X-User-Name）") String userName,
            @ToolParam(description = "目标个人科目 ID；为空或 <=0 时将按 newSubjectName 自动新建个人科目") Long subjectId,
            @ToolParam(description = "新建个人科目名称（当 subjectId 为空时使用）") String newSubjectName,
            @ToolParam(description = "来源文件名，用于记录导入批次") String sourceFileName,
            @ToolParam(description = "题目列表 JSON 数组，每项含 type(1-5)、title、options([{optionKey,content}])、answerJson、analysis、difficulty(1-3)、tags") String questionsJson,
            @ToolParam(description = "可选：追加写入的已有导入批次 ID；为空或 <=0 时新建导入批次", required = false) Long batchId) {
        try {
            Long userId = userIdentityService.resolveUserId(userName);
            if (questionsJson == null || questionsJson.isBlank()) {
                return writeError("questionsJson 不能为空");
            }
            List<ManageRequests.QuestionSaveReq> questions = MAPPER.readValue(
                    questionsJson, new TypeReference<List<ManageRequests.QuestionSaveReq>>() {
                    });
            ManageRequests.BatchAiImportReq req = new ManageRequests.BatchAiImportReq();
            req.setSubjectId(subjectId != null && subjectId > 0 ? subjectId : null);
            req.setNewSubjectName(newSubjectName);
            req.setSourceFileName(sourceFileName);
            req.setBatchId(batchId != null && batchId > 0 ? batchId : null);
            req.setQuestions(questions);

            ManageVOs.BatchAiImportResultVO result = manageService.batchCreateQuestions(userId, req);
            log.info("[practice-mcp] importPersonalQuestions 成功: user={} subjectId={} saved={} failed={}",
                    userName, result.getSubjectId(), result.getSavedCount(), result.getFailedCount());
            return writeOk(Map.of("result", result));
        } catch (Exception e) {
            log.warn("[practice-mcp] importPersonalQuestions 失败: userName={} msg={}", userName, e.getMessage());
            return writeError(e.getMessage());
        }
    }

    private static String writeOk(Map<String, Object> payload) {
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.putAll(payload);
            return MAPPER.writeValueAsString(out);
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"MCP 响应序列化失败\"}";
        }
    }

    private static String writeError(String message) {
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("error", message == null || message.isBlank() ? "MCP 工具调用失败" : message);
            return MAPPER.writeValueAsString(out);
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"MCP 工具调用失败\"}";
        }
    }
}
