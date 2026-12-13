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
 * AI 智能文档识别 → 个人编程题（OJ）入库服务。
 */
@Slf4j
@Service
public class AiOjImportService {

    private static final int DEFAULT_MAX_PROBLEMS = 5;
    private static final int MAX_PROBLEMS_CAP = 20;
    private static final int MAX_COMMIT_PROBLEMS = 30;
    private static final int MIN_STRUCTURED_MAX_TOKENS = 8192;
    private static final Duration LLM_TIMEOUT = Duration.ofSeconds(180);

    private static final String SYSTEM_PROMPT = """
            你是专业的中文算法与在线判题（OJ）编程题设计专家。请根据用户上传的文档内容，精准提取或改编出可直接用于标准输入输出（stdin/stdout）判题的高质量编程题，并严格输出单个 JSON 对象（禁止输出任何 JSON 之外的解释或 Markdown 代码围栏）。

            【强制规则】
            1. 每道编程题必须使用标准输入输出（stdin/stdout）交互，不能依赖特定语言的函数签名（支持 Python 3 与 C11 判题）。
            2. description 使用清晰的 Markdown 排版，必须写明：题目描述、输入格式、输出格式与数据范围约束。
            3. templateCode 可选，若提供则必须是合法的 Python 3 读取 sys.stdin 的起步模板（严禁提供 Java/C++ 代码）。
            4. difficulty 必须是 1(简单) / 2(中等) / 3(困难)；timeLimitMs 默认 2000，memoryLimitMb 默认 256。
            5. testcases 必须包含至少 2 组示例用例（sample=true）以及 3~5 组覆盖边界情况（极值、负数、最小输入、特殊分布等）的隐藏用例（sample=false）；每条用例的 inputData 与 expectedOutput 必须逻辑严谨、计算完全正确，结尾建议带换行符 \\n。
            6. 严格按以下 JSON 结构返回：
            {
              "problems": [
                {
                  "title": "简明题目标题",
                  "description": "完整 Markdown 题面（含输入格式、输出格式、数据范围）",
                  "templateCode": "import sys\\n\\ndef solve() -> None:\\n    pass\\n\\nif __name__ == \\"__main__\\":\\n    solve()\\n",
                  "difficulty": 1,
                  "timeLimitMs": 2000,
                  "memoryLimitMb": 256,
                  "testcases": [
                    { "inputData": "1 2\\n", "expectedOutput": "3\\n", "sample": true },
                    { "inputData": "10 20\\n", "expectedOutput": "30\\n", "sample": true },
                    { "inputData": "-5 5\\n", "expectedOutput": "0\\n", "sample": false },
                    { "inputData": "0 0\\n", "expectedOutput": "0\\n", "sample": false }
                  ]
                }
              ]
            }
            """;

    private final ImportFileTextExtractor textExtractor;
    private final AiOjExtractionParser parser;
    private final ModelResolver modelResolver;
    private final ChatModelGateway chatGateway;
    private final PracticeMcpBridge mcpBridge;

    public AiOjImportService(ImportFileTextExtractor textExtractor,
                             AiOjExtractionParser parser,
                             ModelResolver modelResolver,
                             ChatModelGateway chatGateway,
                             PracticeMcpBridge mcpBridge) {
        this.textExtractor = textExtractor;
        this.parser = parser;
        this.modelResolver = modelResolver;
        this.chatGateway = chatGateway;
        this.mcpBridge = mcpBridge;
    }

    public QuestionImportDtos.ExtractOjResponse extractOjFromFile(String userName,
                                                                  byte[] fileBytes,
                                                                  String originalFileName,
                                                                  String modelKey,
                                                                  Integer maxProblems,
                                                                  String instruction) {
        requireUser(userName);
        ImportFileTextExtractor.ExtractedText extracted = textExtractor.extract(fileBytes, originalFileName);
        int targetCount = (maxProblems == null || maxProblems <= 0)
                ? DEFAULT_MAX_PROBLEMS
                : Math.min(maxProblems, MAX_PROBLEMS_CAP);

        ModelResolver.Resolved resolved;
        try {
            resolved = modelResolver.resolve(userName.trim(), modelKey, null, false);
        } catch (Exception e) {
            throw new QuestionImportException("模型解析失败：" + e.getMessage(), e);
        }

        ModelParams base = resolved.params();
        Integer maxTokens = base.maxTokens() == null
                ? MIN_STRUCTURED_MAX_TOKENS
                : Math.max(base.maxTokens(), MIN_STRUCTURED_MAX_TOKENS);
        Double temp = base.temperature() == null ? 0.2 : Math.min(base.temperature(), 0.35);
        ModelParams params = new ModelParams(base.modelKey(), temp, maxTokens, base.supportsThinking());

        String userPrompt = buildUserPrompt(extracted, targetCount, instruction);
        String rawOutput = collectModelOutput(params, resolved, userPrompt);

        AiOjExtractionParser.ParseOutcome outcome = parser.parse(rawOutput);
        List<QuestionImportDtos.ExtractedOjProblem> problems = outcome.problems();
        List<String> warnings = new ArrayList<>(outcome.warnings());
        if (problems.size() > targetCount) {
            problems = new ArrayList<>(problems.subList(0, targetCount));
            warnings.add("提取数量超过上限，已保留前 " + targetCount + " 道编程题");
        }

        QuestionImportDtos.ExtractOjResponse resp = new QuestionImportDtos.ExtractOjResponse();
        resp.setFileName(extracted.fileName());
        resp.setFileType(extracted.fileType());
        resp.setExtractedChars(extracted.originalChars());
        resp.setTruncated(extracted.truncated());
        resp.setModelUsed(params.modelKey());
        resp.setProblems(problems);
        resp.setWarnings(warnings);
        return resp;
    }

    public QuestionImportDtos.CommitOjResponse commitOjProblems(String userName,
                                                                QuestionImportDtos.CommitOjRequest req) {
        requireUser(userName);
        if (req == null || req.getProblems() == null || req.getProblems().isEmpty()) {
            throw new QuestionImportException("请至少保留 1 道编程题再写入个人 OJ 题库");
        }
        if (req.getProblems().size() > MAX_COMMIT_PROBLEMS) {
            throw new QuestionImportException("单次最多入库 " + MAX_COMMIT_PROBLEMS + " 道编程题");
        }
        return mcpBridge.importPersonalOjProblems(userName.trim(), req);
    }

    private String collectModelOutput(ModelParams params,
                                      ModelResolver.Resolved resolved,
                                      String userPrompt) {
        StringBuilder sb = new StringBuilder();
        try {
            List<ChatModelGateway.ChatChunk> chunks = chatGateway
                    .stream(List.of(new CtxMessage("user", userPrompt)), params, SYSTEM_PROMPT, null, resolved.route())
                    .collectList()
                    .block(LLM_TIMEOUT);
            if (chunks != null) {
                for (ChatModelGateway.ChatChunk c : chunks) {
                    if (c != null && c.text() != null) {
                        sb.append(c.text());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[oj-ai-import] 调用大模型提取编程题失败: model={} msg={}", params.modelKey(), e.getMessage());
            throw new QuestionImportException("调用 AI 模型识别编程题文档失败：" + rootMessage(e), e);
        }
        return sb.toString();
    }

    private static String buildUserPrompt(ImportFileTextExtractor.ExtractedText extracted,
                                          int targetCount,
                                          String instruction) {
        StringBuilder sb = new StringBuilder();
        sb.append("来源文件名：").append(extracted.fileName()).append('\n');
        sb.append("期望提取/生成编程题数量上限：最多 ").append(targetCount)
                .append(" 道（如果文档中本身有明确编程题，请逐题忠实提取并补齐完整隐藏测试用例；如果是算法讲义或知识点笔记，请据此设计标准 stdin/stdout 编程题）。\n");
        if (instruction != null && !instruction.isBlank()) {
            sb.append("用户附加要求：").append(instruction.trim()).append('\n');
        }
        sb.append("\n=== 文档正文开始 ===\n");
        sb.append(extracted.text());
        sb.append("\n=== 文档正文结束 ===\n");
        sb.append("请严格返回单个 JSON 对象。");
        return sb.toString();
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
