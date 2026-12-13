package org.leon.aimodule.questionimport;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.model.function.FunctionCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 刷题模块 MCP 工具调用桥接器。
 *
 * <p>优先通过 Spring AI MCP Client 发现并调用 PracticeModule 暴露的 MCP 工具
 * （{@code listPersonalSubjects} / {@code importPersonalQuestions}），将 AI 识别出的题目
 * 直接写入用户的个人题库数据库；当 MCP 通道暂不可用时（例如服务启动顺序差异或本地关闭 MCP），
 * 自动平滑降级到 PracticeModule 的内部 HTTP 批量导入接口（携带 X-Internal-Token + X-User-Name），
 * 并在响应中如实返回 {@code via: "mcp" | "http-fallback"}。
 */
@Slf4j
@Component
public class PracticeMcpBridge {

    public static final String TOOL_LIST_SUBJECTS = "listPersonalSubjects";
    public static final String TOOL_IMPORT_QUESTIONS = "importPersonalQuestions";
    public static final String TOOL_IMPORT_OJ_PROBLEMS = "importPersonalOjProblems";

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final ObjectProvider<ToolCallbackProvider> toolCallbackProviders;
    private final WebClient webClient;
    private final String internalToken;

    public PracticeMcpBridge(
            ObjectProvider<ToolCallbackProvider> toolCallbackProviders,
            @Value("${practice.base-url:http://localhost:8102}") String practiceBaseUrl,
            @Value("${practice.internal-token:ez-practice-internal-token-2026}") String internalToken) {
        this.toolCallbackProviders = toolCallbackProviders;
        this.webClient = WebClient.builder().baseUrl(practiceBaseUrl).build();
        this.internalToken = internalToken;
    }

    public QuestionImportDtos.SubjectsResponse listPersonalSubjects(String userName) {
        Optional<FunctionCallback> mcpTool = findMcpTool(TOOL_LIST_SUBJECTS);
        if (mcpTool.isPresent()) {
            FunctionCallback tool = mcpTool.get();
            try {
                String argsJson = MAPPER.writeValueAsString(Map.of("userName", userName));
                String raw = tool.call(argsJson);
                JsonNode root = unwrapMcpPayload(raw);
                if (!root.path("ok").asBoolean(false)) {
                    throw new QuestionImportException(root.path("error").asText("通过 MCP 查询个人科目失败"));
                }
                List<QuestionImportDtos.PersonalSubjectDto> list = MAPPER.convertValue(
                        root.path("subjects"),
                        new TypeReference<List<QuestionImportDtos.PersonalSubjectDto>>() {
                        });
                QuestionImportDtos.SubjectsResponse resp = new QuestionImportDtos.SubjectsResponse();
                resp.setVia("mcp");
                resp.setMcpToolName(tool.getName());
                resp.setSubjects(list == null ? List.of() : list);
                return resp;
            } catch (QuestionImportException e) {
                throw e;
            } catch (Exception e) {
                log.warn("[practice-mcp-bridge] MCP 工具 {} 调用失败，降级到 HTTP 接口: {}",
                        tool.getName(), e.getMessage());
            }
        }
        return listPersonalSubjectsViaHttp(userName);
    }

    public QuestionImportDtos.CommitResponse importPersonalQuestions(
            String userName, QuestionImportDtos.CommitRequest req) {
        Optional<FunctionCallback> mcpTool = findMcpTool(TOOL_IMPORT_QUESTIONS);
        if (mcpTool.isPresent()) {
            FunctionCallback tool = mcpTool.get();
            try {
                Map<String, Object> args = new LinkedHashMap<>();
                args.put("userName", userName);
                args.put("subjectId", req.getSubjectId() == null ? 0L : req.getSubjectId());
                args.put("newSubjectName", req.getNewSubjectName() == null ? "" : req.getNewSubjectName());
                args.put("sourceFileName", req.getSourceFileName() == null ? "" : req.getSourceFileName());
                args.put("questionsJson", MAPPER.writeValueAsString(req.getQuestions()));
                args.put("batchId", req.getBatchId() == null ? 0L : req.getBatchId());

                String raw = tool.call(MAPPER.writeValueAsString(args));
                JsonNode root = unwrapMcpPayload(raw);
                if (!root.path("ok").asBoolean(false)) {
                    throw new QuestionImportException(root.path("error").asText("通过 MCP 写入个人题库失败"));
                }
                JsonNode resultNode = root.path("result");
                QuestionImportDtos.CommitResponse resp =
                        MAPPER.convertValue(resultNode, QuestionImportDtos.CommitResponse.class);
                resp.setVia("mcp");
                resp.setMcpToolName(tool.getName());
                return resp;
            } catch (QuestionImportException e) {
                throw e;
            } catch (Exception e) {
                log.warn("[practice-mcp-bridge] MCP 工具 {} 调用失败，降级到 HTTP 接口: {}",
                        tool.getName(), e.getMessage());
            }
        }
        return importPersonalQuestionsViaHttp(userName, req);
    }

    public QuestionImportDtos.CommitOjResponse importPersonalOjProblems(
            String userName, QuestionImportDtos.CommitOjRequest req) {
        Optional<FunctionCallback> mcpTool = findMcpTool(TOOL_IMPORT_OJ_PROBLEMS);
        if (mcpTool.isPresent()) {
            FunctionCallback tool = mcpTool.get();
            try {
                Map<String, Object> args = new LinkedHashMap<>();
                args.put("userName", userName);
                args.put("sourceFileName", req.getSourceFileName() == null ? "" : req.getSourceFileName());
                args.put("problemsJson", MAPPER.writeValueAsString(req.getProblems()));

                String raw = tool.call(MAPPER.writeValueAsString(args));
                JsonNode root = unwrapMcpPayload(raw);
                if (!root.path("ok").asBoolean(false)) {
                    throw new QuestionImportException(root.path("error").asText("通过 MCP 写入个人编程题失败"));
                }
                JsonNode resultNode = root.path("result");
                QuestionImportDtos.CommitOjResponse resp =
                        MAPPER.convertValue(resultNode, QuestionImportDtos.CommitOjResponse.class);
                resp.setVia("mcp");
                resp.setMcpToolName(tool.getName());
                return resp;
            } catch (QuestionImportException e) {
                throw e;
            } catch (Exception e) {
                log.warn("[practice-mcp-bridge] MCP 工具 {} 调用失败，降级到 HTTP 接口: {}",
                        tool.getName(), e.getMessage());
            }
        }
        return importPersonalOjProblemsViaHttp(userName, req);
    }

    Optional<FunctionCallback> findMcpTool(String shortName) {
        if (toolCallbackProviders == null) {
            return Optional.empty();
        }
        for (ToolCallbackProvider provider : toolCallbackProviders.orderedStream().toList()) {
            FunctionCallback[] callbacks = provider.getToolCallbacks();
            if (callbacks == null) {
                continue;
            }
            for (FunctionCallback cb : callbacks) {
                if (cb == null || cb.getName() == null) {
                    continue;
                }
                String name = cb.getName();
                if (name.equals(shortName)
                        || name.endsWith("_" + shortName)
                        || name.endsWith("." + shortName)
                        || name.endsWith("/" + shortName)) {
                    return Optional.of(cb);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * 解包 Spring AI 1.0.0-M7 MCP Client 返回的结果字符串：
     * 可能是直接 JSON、双层转义字符串、或 MCP TextContent 数组 {@code [{"type":"text","text":"..."}]}。
     */
    static JsonNode unwrapMcpPayload(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("MCP 工具返回空响应");
        }
        try {
            JsonNode current = MAPPER.readTree(raw);
            for (int depth = 0; depth < 4; depth++) {
                if (current.isTextual()) {
                    current = MAPPER.readTree(current.asText());
                } else if (current.isArray() && !current.isEmpty() && current.get(0).has("text")) {
                    current = MAPPER.readTree(current.get(0).get("text").asText());
                } else if (current.isObject()
                        && current.has("content")
                        && current.get("content").isArray()
                        && !current.get("content").isEmpty()
                        && current.get("content").get(0).has("text")) {
                    current = MAPPER.readTree(current.get("content").get(0).get("text").asText());
                } else {
                    break;
                }
            }
            return current;
        } catch (Exception e) {
            throw new IllegalStateException("无法解析 MCP 工具响应：" + e.getMessage(), e);
        }
    }

    private QuestionImportDtos.SubjectsResponse listPersonalSubjectsViaHttp(String userName) {
        try {
            String body = webClient.get()
                    .uri("/practice/my/subjects")
                    .header("X-Internal-Token", internalToken)
                    .header("X-User-Name", userName)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofSeconds(15));
            JsonNode envelope = parsePracticeResult(body, "查询个人科目失败");
            List<QuestionImportDtos.PersonalSubjectDto> subjects = MAPPER.convertValue(
                    envelope.path("data"),
                    new TypeReference<List<QuestionImportDtos.PersonalSubjectDto>>() {
                    });
            QuestionImportDtos.SubjectsResponse resp = new QuestionImportDtos.SubjectsResponse();
            resp.setVia("http-fallback");
            resp.setMcpToolName(null);
            resp.setSubjects(subjects == null ? List.of() : subjects);
            return resp;
        } catch (QuestionImportException e) {
            throw e;
        } catch (Exception e) {
            throw new QuestionImportException("无法连接刷题模块获取个人科目，请确认 PracticeModule 已启动", e);
        }
    }

    private QuestionImportDtos.CommitResponse importPersonalQuestionsViaHttp(
            String userName, QuestionImportDtos.CommitRequest req) {
        try {
            String body = webClient.post()
                    .uri("/practice/my/questions/batch-ai")
                    .header("X-Internal-Token", internalToken)
                    .header("X-User-Name", userName)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(req)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofSeconds(30));
            JsonNode envelope = parsePracticeResult(body, "批量写入个人题库失败");
            QuestionImportDtos.CommitResponse resp =
                    MAPPER.convertValue(envelope.path("data"), QuestionImportDtos.CommitResponse.class);
            resp.setVia("http-fallback");
            resp.setMcpToolName(null);
            return resp;
        } catch (QuestionImportException e) {
            throw e;
        } catch (Exception e) {
            throw new QuestionImportException("写入个人题库失败，请确认 PracticeModule 服务运行正常", e);
        }
    }

    private QuestionImportDtos.CommitOjResponse importPersonalOjProblemsViaHttp(
            String userName, QuestionImportDtos.CommitOjRequest req) {
        try {
            String body = webClient.post()
                    .uri("/practice/my/oj/problems/batch")
                    .header("X-Internal-Token", internalToken)
                    .header("X-User-Name", userName)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(req)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofSeconds(30));
            JsonNode envelope = parsePracticeResult(body, "批量写入个人编程题失败");
            QuestionImportDtos.CommitOjResponse resp =
                    MAPPER.convertValue(envelope.path("data"), QuestionImportDtos.CommitOjResponse.class);
            resp.setVia("http-fallback");
            resp.setMcpToolName(null);
            return resp;
        } catch (QuestionImportException e) {
            throw e;
        } catch (Exception e) {
            throw new QuestionImportException("写入个人编程题失败，请确认 PracticeModule 服务运行正常", e);
        }
    }

    private static JsonNode parsePracticeResult(String body, String fallbackMsg) throws Exception {
        if (body == null || body.isBlank()) {
            throw new QuestionImportException(fallbackMsg);
        }
        JsonNode root = MAPPER.readTree(body);
        int code = root.path("code").asInt(-1);
        if (code != 1 && code != 200) {
            String msg = root.path("message").asText(root.path("msg").asText(fallbackMsg));
            throw new QuestionImportException(msg);
        }
        return root;
    }
}
