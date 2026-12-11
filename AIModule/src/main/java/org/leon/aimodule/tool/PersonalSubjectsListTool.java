package org.leon.aimodule.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.leon.aimodule.questionimport.PracticeMcpBridge;
import org.leon.aimodule.questionimport.QuestionImportDtos;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 对话内置工具：查询当前用户的个人题库科目列表（底层通过刷题模块 MCP 工具调用）。
 */
@Slf4j
@Component
public class PersonalSubjectsListTool implements ChatTool {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final PracticeMcpBridge mcpBridge;

    public PersonalSubjectsListTool(PracticeMcpBridge mcpBridge) {
        this.mcpBridge = mcpBridge;
    }

    @Override
    public String name() {
        return "list_personal_subjects";
    }

    @Override
    public String description() {
        return "查询当前用户的个人题库科目列表（通过刷题模块 MCP 工具获取）。"
                + "当用户询问自己有哪些个人题库科目，或在往个人题库存题前需要确认已有科目 ID 时调用。";
    }

    @Override
    public String parametersSchema() {
        return """
                {
                  "type": "object",
                  "properties": {}
                }
                """;
    }

    @Override
    public String execute(String argumentsJson, String userName) {
        try {
            QuestionImportDtos.SubjectsResponse resp = mcpBridge.listPersonalSubjects(userName);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("via", resp.getVia());
            out.put("subjects", resp.getSubjects());
            return MAPPER.writeValueAsString(out);
        } catch (Exception e) {
            log.warn("[tool] list_personal_subjects 失败 user={} err={}", userName, e.getMessage());
            return "{\"ok\":false,\"message\":\"查询个人题库科目失败：" + safeMsg(e.getMessage()) + "\"}";
        }
    }

    private static String safeMsg(String m) {
        return m == null ? "请稍后重试" : m.replace("\"", "'");
    }
}
