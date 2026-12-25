package org.leon.aimodule.questionimport;

import lombok.extern.slf4j.Slf4j;
import org.leon.aimodule.chat.service.CtxMessage;
import org.leon.aimodule.chat.service.ModelParams;
import org.leon.aimodule.chat.service.ModelResolver;
import org.leon.aimodule.chat.stream.ChatModelGateway;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 智能文件识别转个人题库核心编排服务：
 * 1) 解析上传文档纯文本（PDF / Word / Markdown / TXT / CSV / JSON）
 * 2) 调用当前用户选定或默认的大模型生成结构化题目 JSON 并校验规范化
 * 3) 通过 {@link PracticeMcpBridge} 调用刷题模块 MCP 工具直接写入用户个人题库数据库
 */
@Slf4j
@Service
public class AiQuestionImportService {

    private static final int DEFAULT_MAX_QUESTIONS = 15;
    private static final int MAX_QUESTIONS_CAP = 50;
    public static final int MAX_COMMIT_QUESTIONS = 2_000;
    public static final int COMMIT_BATCH_SIZE = 60;
    private static final int MIN_STRUCTURED_MAX_TOKENS = 8192;
    private static final Duration LLM_TIMEOUT = Duration.ofSeconds(180);
    private static final Duration CHUNK_LLM_TIMEOUT = Duration.ofSeconds(120);

    private static final String SYSTEM_PROMPT = """
            你是专业的中文学习题库结构化专家。请根据用户上传的文档内容，精准识别或提炼出高质量的练习题目，并严格输出单个 JSON 对象（禁止在 JSON 之外输出任何解释、开场白或 Markdown 围栏）。

            【规则】
            1. 如果文档本身包含题目/试题/练习，请忠实提取每道题的题干、选项、正确答案，并补充清晰精炼的解析和知识点标签。
            2. 如果文档是课堂笔记、教材章节或知识点总结，请围绕核心概念、易错点和高频考点自主命题，覆盖合适题型。
            3. 支持五种题型（type 必须是 1~5 的整数，严格对齐后端 QuestionPayloadValidator 校验口径）：
               - 1 单选题：options 提供 2~8 个选项（optionKey 为 A~H），answerJson 必须是 JSON 字符串如 "\\"A\\""
               - 2 多选题：options 提供 2~8 个选项（optionKey 为 A~H），answerJson 必须是字母数组 JSON 如 "[\\"A\\",\\"C\\"]"
               - 3 判断题：options 为 []，answerJson 必须是 "true" 或 "false"
               - 4 填空题：options 为 []，answerJson 必须是字符串数组 JSON 如 "[\\"答案1\\",\\"答案2\\"]"（同义答案可嵌套子数组）
               - 5 简答题：options 为 []，answerJson 必须是 JSON 字符串如 "\\"参考答案要点\\""
            4. difficulty 必须是 1(简单) / 2(中等) / 3(困难)；tags 为 1~4 个简短中文知识点标签（每个 ≤ 32 字）。
            5. 富文本（代码与图片）保留规范：
               - 原文档含代码片段时，在 title / options[].content / analysis 中保留标准 Markdown 围栏代码块并标注语言（如 ```python、```java、```c、```sql），保留原始缩进与换行。
               - 原文档含图片链接（如 ![说明](https://...) 或 MinIO 路径）时，务必在原位保留外链图片地址；优先直接写图片 URL 以减少 MinIO 存储与流量开支，严禁生成或内嵌 Base64 图片（data:image/...;base64,...）。
            6. 严格按以下 JSON 结构返回：
            {
              "suggestedSubjectName": "简短科目名（2~20字）",
              "questions": [
                {
                  "type": 1,
                  "title": "完整题干",
                  "options": [
                    {"optionKey": "A", "content": "选项内容"},
                    {"optionKey": "B", "content": "选项内容"},
                    {"optionKey": "C", "content": "选项内容"},
                    {"optionKey": "D", "content": "选项内容"}
                  ],
                  "answerJson": "\\"A\\"",
                  "analysis": "精炼准确的解析",
                  "difficulty": 2,
                  "tags": ["知识点1"]
                }
              ]
            }
            """;

    private final ImportFileTextExtractor textExtractor;
    private final AiQuestionExtractionParser parser;
    private final ModelResolver modelResolver;
    private final ChatModelGateway chatGateway;
    private final PracticeMcpBridge mcpBridge;

    public AiQuestionImportService(ImportFileTextExtractor textExtractor,
                                   AiQuestionExtractionParser parser,
                                   ModelResolver modelResolver,
                                   ChatModelGateway chatGateway,
                                   PracticeMcpBridge mcpBridge) {
        this.textExtractor = textExtractor;
        this.parser = parser;
        this.modelResolver = modelResolver;
        this.chatGateway = chatGateway;
        this.mcpBridge = mcpBridge;
    }

    public QuestionImportDtos.SubjectsResponse listSubjects(String userName) {
        requireUser(userName);
        return mcpBridge.listPersonalSubjects(userName.trim());
    }

    /** 仅提取上传文档的纯文本，供 AI 聊天框内拖拽/上传文件后直接注入对话上下文使用。 */
    public QuestionImportDtos.ParsedFileTextResponse parseFileText(String userName,
                                                                   byte[] fileBytes,
                                                                   String originalFileName) {
        requireUser(userName);
        ImportFileTextExtractor.ExtractedText extracted = textExtractor.extract(fileBytes, originalFileName);
        QuestionImportDtos.ParsedFileTextResponse resp = new QuestionImportDtos.ParsedFileTextResponse();
        resp.setFileName(extracted.fileName());
        resp.setFileType(extracted.fileType());
        resp.setExtractedChars(extracted.originalChars());
        resp.setTruncated(extracted.truncated());
        resp.setText(extracted.text());
        return resp;
    }

    public QuestionImportDtos.ExtractResponse extractFromFile(String userName,
                                                              byte[] fileBytes,
                                                              String originalFileName,
                                                              String modelKey,
                                                              Integer maxQuestions,
                                                              String instruction) {
        requireUser(userName);
        ImportFileTextExtractor.ExtractedText extracted = textExtractor.extract(fileBytes, originalFileName);
        int targetCount = resolveMaxQuestions(maxQuestions);

        ModelResolver.Resolved resolved = resolveModelForImport(userName, modelKey);
        ModelParams params = buildImportModelParams(resolved.params());

        String userPrompt = buildUserPrompt(extracted, targetCount, instruction);
        String rawOutput = collectModelOutput(params, resolved, userPrompt, LLM_TIMEOUT);

        AiQuestionExtractionParser.ParseOutcome outcome =
                parser.parse(rawOutput, ImportFileTextExtractor.baseNameOf(extracted.fileName()));

        QuestionImportDtos.ExtractResponse resp = new QuestionImportDtos.ExtractResponse();
        resp.setFileName(extracted.fileName());
        resp.setFileType(extracted.fileType());
        resp.setExtractedChars(extracted.originalChars());
        resp.setTruncated(extracted.truncated());
        resp.setModelUsed(params.modelKey());
        resp.setSuggestedSubjectName(outcome.suggestedSubjectName());
        resp.setQuestions(outcome.questions());
        resp.setWarnings(outcome.warnings());
        return resp;
    }

    /** 供大文档分片任务调用：解析当前用户选定模型并封装结构化输出参数。 */
    ModelResolver.Resolved resolveModelForImport(String userName, String modelKey) {
        try {
            // 优先使用非深度思考模式以加快结构化 JSON 产出；若模型自身是推理模型，解析器会自动剥离 <think>
            return modelResolver.resolve(userName.trim(), modelKey, null, false);
        } catch (Exception e) {
            throw new QuestionImportException("模型解析失败：" + e.getMessage(), e);
        }
    }

    ModelParams buildImportModelParams(ModelParams base) {
        Integer maxTokens = base.maxTokens() == null
                ? MIN_STRUCTURED_MAX_TOKENS
                : Math.max(base.maxTokens(), MIN_STRUCTURED_MAX_TOKENS);
        Double temp = base.temperature() == null ? 0.2 : Math.min(base.temperature(), 0.35);
        return new ModelParams(
                base.modelKey(),
                temp,
                maxTokens,
                base.supportsThinking()
        );
    }

    /** 对单个语义分片调用大模型并解析为规范题目。 */
    AiQuestionExtractionParser.ParseOutcome extractChunk(ModelResolver.Resolved resolved,
                                                         ModelParams params,
                                                         String fileName,
                                                         DocumentChunker.TextChunk chunk,
                                                         int chunkIndexOneBased,
                                                         int totalChunks,
                                                         int chunkTargetCount,
                                                         String instruction) {
        String userPrompt = buildChunkPrompt(
                fileName, chunk, chunkIndexOneBased, totalChunks, chunkTargetCount, instruction);
        String rawOutput = collectModelOutput(params, resolved, userPrompt, CHUNK_LLM_TIMEOUT);
        return parser.parse(rawOutput, ImportFileTextExtractor.baseNameOf(fileName));
    }

    public QuestionImportDtos.CommitResponse commitQuestions(String userName,
                                                             QuestionImportDtos.CommitRequest req) {
        requireUser(userName);
        if (req == null || req.getQuestions() == null || req.getQuestions().isEmpty()) {
            throw new QuestionImportException("请至少保留 1 道有效题目再写入个人题库");
        }
        int total = req.getQuestions().size();
        if (total > MAX_COMMIT_QUESTIONS) {
            throw new QuestionImportException("单次最多导入 " + MAX_COMMIT_QUESTIONS + " 道题目");
        }
        String trimmedUser = userName.trim();
        if (total <= COMMIT_BATCH_SIZE) {
            return mcpBridge.importPersonalQuestions(trimmedUser, req);
        }

        // 大批量自动按 COMMIT_BATCH_SIZE 分批写入同一个科目与同一个导入批次
        Long resolvedSubjectId = req.getSubjectId();
        String resolvedSubjectName = req.getNewSubjectName();
        Long resolvedBatchId = req.getBatchId();
        String via = null;
        String mcpToolName = null;
        int savedTotal = 0;
        int failedTotal = 0;
        List<Long> allIds = new ArrayList<>(total);
        List<String> allErrors = new ArrayList<>();

        for (int start = 0; start < total; start += COMMIT_BATCH_SIZE) {
            int end = Math.min(total, start + COMMIT_BATCH_SIZE);
            QuestionImportDtos.CommitRequest sub = new QuestionImportDtos.CommitRequest();
            sub.setSubjectId(resolvedSubjectId);
            sub.setNewSubjectName(resolvedSubjectId == null ? resolvedSubjectName : null);
            sub.setSourceFileName(req.getSourceFileName());
            sub.setBatchId(resolvedBatchId);
            sub.setQuestions(req.getQuestions().subList(start, end));

            QuestionImportDtos.CommitResponse part = mcpBridge.importPersonalQuestions(trimmedUser, sub);
            if (part.getSubjectId() != null) {
                resolvedSubjectId = part.getSubjectId();
            }
            if (part.getSubjectName() != null && !part.getSubjectName().isBlank()) {
                resolvedSubjectName = part.getSubjectName();
            }
            if (part.getBatchId() != null) {
                resolvedBatchId = part.getBatchId();
            }
            if (via == null) {
                via = part.getVia();
                mcpToolName = part.getMcpToolName();
            }
            savedTotal += part.getSavedCount();
            failedTotal += part.getFailedCount();
            if (part.getQuestionIds() != null) {
                allIds.addAll(part.getQuestionIds());
            }
            if (part.getErrors() != null) {
                allErrors.addAll(part.getErrors());
            }
        }

        QuestionImportDtos.CommitResponse merged = new QuestionImportDtos.CommitResponse();
        merged.setVia(via);
        merged.setMcpToolName(mcpToolName);
        merged.setBatchId(resolvedBatchId);
        merged.setSubjectId(resolvedSubjectId);
        merged.setSubjectName(resolvedSubjectName);
        merged.setTotalRequested(total);
        merged.setSavedCount(savedTotal);
        merged.setFailedCount(failedTotal);
        merged.setQuestionIds(allIds);
        merged.setErrors(allErrors);
        return merged;
    }

    private String collectModelOutput(ModelParams params,
                                      ModelResolver.Resolved resolved,
                                      String userPrompt,
                                      Duration timeout) {
        StringBuilder sb = new StringBuilder();
        try {
            List<ChatModelGateway.ChatChunk> chunks = chatGateway
                    .stream(List.of(new CtxMessage("user", userPrompt)), params, SYSTEM_PROMPT, null, resolved.route())
                    .collectList()
                    .block(timeout);
            if (chunks != null) {
                for (ChatModelGateway.ChatChunk c : chunks) {
                    if (c != null && c.text() != null) {
                        sb.append(c.text());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[question-import] 调用大模型提取题目失败: model={} msg={}", params.modelKey(), e.getMessage());
            throw new QuestionImportException("调用 AI 模型识别文档失败：" + rootMessage(e), e);
        }
        return sb.toString();
    }

    private static String buildChunkPrompt(String fileName,
                                           DocumentChunker.TextChunk chunk,
                                           int chunkIndexOneBased,
                                           int totalChunks,
                                           int chunkTargetCount,
                                           String instruction) {
        StringBuilder sb = new StringBuilder();
        sb.append("来源文件名：").append(fileName).append('\n');
        sb.append("分片位置：第 ").append(chunkIndexOneBased).append(" / ").append(totalChunks).append(" 片");
        if (chunk.sectionHint() != null && !chunk.sectionHint().isBlank()) {
            sb.append("（所属章节：").append(chunk.sectionHint()).append("）");
        }
        sb.append('\n');
        sb.append("本片段目标题数上限：最多 ").append(chunkTargetCount)
                .append(" 道。请充分覆盖本片段内每一个独立试题、高频词条或核心知识点，不要遗漏前半或后半条目。\n");
        sb.append("若本片段属于词汇表/名词清单，请尽量为本片内不同词条分别出题（如词义辨析单选、填空或简答），题干中不要带固定编号前缀。\n");
        if (instruction != null && !instruction.isBlank()) {
            sb.append("用户附加要求：").append(instruction.trim()).append('\n');
        }
        sb.append("\n=== 当前分片正文开始 ===\n");
        sb.append(chunk.text());
        sb.append("\n=== 当前分片正文结束 ===\n");
        sb.append("请严格返回单个 JSON 对象。");
        return sb.toString();
    }

    private static String buildUserPrompt(ImportFileTextExtractor.ExtractedText extracted,
                                          int targetCount,
                                          String instruction) {
        StringBuilder sb = new StringBuilder();
        sb.append("来源文件名：").append(extracted.fileName()).append('\n');
        sb.append("期望题目数量上限：最多 ").append(targetCount).append(" 道（按文档内容实际信息量产出，宁缺毋滥）\n");
        if (instruction != null && !instruction.isBlank()) {
            sb.append("用户附加要求：").append(instruction.trim()).append('\n');
        }
        sb.append("\n=== 文档正文开始 ===\n");
        sb.append(extracted.text());
        sb.append("\n=== 文档正文结束 ===\n");
        sb.append("请严格返回 JSON 对象。");
        return sb.toString();
    }

    private static int resolveMaxQuestions(Integer raw) {
        if (raw == null || raw <= 0) {
            return DEFAULT_MAX_QUESTIONS;
        }
        return Math.min(raw, MAX_QUESTIONS_CAP);
    }

    private static void requireUser(String userName) {
        if (userName == null || userName.isBlank()) {
            throw new QuestionImportException("未获取到当前登录用户身份，请重新登录");
        }
    }

    private static String rootMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getMessage() == null || cur.getMessage().isBlank()
                ? cur.getClass().getSimpleName()
                : cur.getMessage();
    }
}
