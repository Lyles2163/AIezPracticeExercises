package org.leon.aimodule.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.leon.aimodule.questionimport.AiQuestionExtractionParser;
import org.leon.aimodule.questionimport.PracticeMcpBridge;
import org.leon.aimodule.questionimport.QuestionImportDtos;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 对话内置工具：将对话或文档中分析出的题目直接通过刷题模块 MCP 工具写入当前用户的个人题库数据库。
 */
@Slf4j
@Component
public class PersonalQuestionBankSaveTool implements ChatTool {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AiQuestionExtractionParser parser;
    private final PracticeMcpBridge mcpBridge;

    public PersonalQuestionBankSaveTool(AiQuestionExtractionParser parser,
                                        PracticeMcpBridge mcpBridge) {
        this.parser = parser;
        this.mcpBridge = mcpBridge;
    }

    @Override
    public String name() {
        return "save_personal_questions";
    }

    @Override
    public String description() {
        return "将题目批量保存到当前用户的个人题库数据库（底层调用刷题模块 MCP 工具 importPersonalQuestions）。"
                + "当用户上传文件或发来学习资料、要求把内容整理成题目并存入个人题库时调用。";
    }

    @Override
    public String parametersSchema() {
        return """
                {
                  "type": "object",
                  "required": ["questions"],
                  "properties": {
                    "subjectId": {
                      "type": "integer",
                      "description": "可选，目标个人科目 ID；为空时将使用 newSubjectName 自动新建个人科目"
                    },
                    "newSubjectName": {
                      "type": "string",
                      "description": "新建个人科目名称（当 subjectId 未提供时必填，如 '数据库期末复习'）"
                    },
                    "sourceFileName": {
                      "type": "string",
                      "description": "可选，来源文件名"
                    },
                    "questions": {
                      "type": "array",
                      "description": "题目列表（每题含 type:1单选/2多选/3判断/4填空/5简答, title, options, answerJson, analysis, difficulty:1-3, tags）",
                      "items": {
                        "type": "object",
                        "required": ["type", "title", "answerJson"],
                        "properties": {
                          "type": { "type": "integer" },
                          "title": { "type": "string" },
                          "options": {
                            "type": "array",
                            "items": {
                              "type": "object",
                              "properties": {
                                "optionKey": { "type": "string" },
                                "content": { "type": "string" }
                              }
                            }
                          },
                          "answerJson": { "type": "string" },
                          "analysis": { "type": "string" },
                          "difficulty": { "type": "integer" },
                          "tags": {
                            "type": "array",
                            "items": { "type": "string" }
                          }
                        }
                      }
                    }
                  }
                }
                """;
    }

    @Override
    public String execute(String argumentsJson, String userName) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return "{\"ok\":false,\"message\":\"缺少题目参数 questions\"}";
        }
        try {
            JsonNode args = MAPPER.readTree(argumentsJson);
            Long subjectId = args.hasNonNull("subjectId") && args.get("subjectId").asLong() > 0
                    ? args.get("subjectId").asLong()
                    : null;
            String newSubjectName = args.path("newSubjectName").asText("").trim();
            String sourceFileName = args.path("sourceFileName").asText("AI对话入库.json").trim();

            AiQuestionExtractionParser.ParseOutcome outcome =
                    parser.parse(argumentsJson, newSubjectName.isEmpty() ? "AI 个人题库" : newSubjectName);

            QuestionImportDtos.CommitRequest req = new QuestionImportDtos.CommitRequest();
            req.setSubjectId(subjectId);
            req.setNewSubjectName(subjectId == null ? outcome.suggestedSubjectName() : null);
            req.setSourceFileName(sourceFileName);
            req.setQuestions(outcome.questions());

            QuestionImportDtos.CommitResponse saved = mcpBridge.importPersonalQuestions(userName, req);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("via", saved.getVia());
            out.put("mcpToolName", saved.getMcpToolName());
            out.put("subjectId", saved.getSubjectId());
            out.put("subjectName", saved.getSubjectName());
            out.put("savedCount", saved.getSavedCount());
            out.put("failedCount", saved.getFailedCount());
            out.put("warnings", outcome.warnings());
            return MAPPER.writeValueAsString(out);
        } catch (Exception e) {
            log.warn("[tool] save_personal_questions 执行失败 user={} err={}", userName, e.getMessage());
            return "{\"ok\":false,\"message\":\"写入个人题库失败：" + safeMsg(e.getMessage()) + "\"}";
        }
    }

    private static String safeMsg(String m) {
        return m == null ? "请检查题目格式后重试" : m.replace("\"", "'");
    }
}
