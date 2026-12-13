package org.leon.aimodule.questionimport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析并规范化大模型输出的编程题（OJ）JSON。
 * 自动剥离 <think> 与 Markdown 代码围栏，并保障每题含合法题面、时空限制与有效测试用例。
 */
@Component
public class AiOjExtractionParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern THINK_BLOCK = Pattern.compile("(?is)<think>.*?</think>");
    private static final Pattern CODE_FENCE = Pattern.compile("(?s)```(?:json)?\\s*(.*?)\\s*```");
    private static final Pattern FIRST_INT = Pattern.compile("(\\d+)");

    public record ParseOutcome(
            List<QuestionImportDtos.ExtractedOjProblem> problems,
            List<String> warnings
    ) {
    }

    public ParseOutcome parse(String rawModelOutput) {
        if (rawModelOutput == null || rawModelOutput.isBlank()) {
            throw new QuestionImportException("AI 模型返回为空，未能提取出编程题");
        }
        String cleaned = stripThinkAndFences(rawModelOutput);
        JsonNode root = parseJsonTree(cleaned);

        JsonNode arrayNode;
        if (root.isArray()) {
            arrayNode = root;
        } else if (root.isObject()) {
            arrayNode = root.path("problems");
            if (!arrayNode.isArray()) {
                arrayNode = root.path("items");
            }
            if (!arrayNode.isArray() && root.has("title")) {
                // 单题对象兜底
                List<QuestionImportDtos.ExtractedOjProblem> single = new ArrayList<>();
                List<String> warnings = new ArrayList<>();
                single.add(normalizeOne(root, warnings));
                return new ParseOutcome(single, warnings);
            }
        } else {
            throw new QuestionImportException("AI 输出不是合法的编程题 JSON 结构");
        }

        if (arrayNode == null || !arrayNode.isArray() || arrayNode.isEmpty()) {
            throw new QuestionImportException("AI 未能从文档中识别或生成任何编程题");
        }

        List<QuestionImportDtos.ExtractedOjProblem> valid = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (int i = 0; i < arrayNode.size(); i++) {
            JsonNode item = arrayNode.get(i);
            try {
                valid.add(normalizeOne(item, warnings));
            } catch (IllegalArgumentException e) {
                warnings.add("已跳过第 " + (i + 1) + " 道编程题：" + e.getMessage());
            }
        }
        if (valid.isEmpty()) {
            String detail = warnings.isEmpty()
                    ? "所有识别结果均不合法"
                    : String.join("；", warnings.stream().limit(3).toList());
            throw new QuestionImportException("未能解析出合法编程题：" + detail);
        }
        return new ParseOutcome(valid, warnings);
    }

    private QuestionImportDtos.ExtractedOjProblem normalizeOne(JsonNode n, List<String> warnings) {
        if (n == null || !n.isObject()) {
            throw new IllegalArgumentException("题目节点不是 JSON 对象");
        }
        String title = readText(n, "title", "name");
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("缺少题目标题");
        }
        title = title.trim();
        if (title.length() > 128) {
            title = title.substring(0, 128);
        }

        String description = readText(n, "description", "statement", "content");
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("缺少题目描述");
        }
        description = normalizeNewlines(description).trim();

        String templateCode = readText(n, "templateCode", "template_code", "starterCode");
        if (templateCode != null) {
            templateCode = normalizeNewlines(templateCode);
            if (templateCode.isBlank() || looksLikeJavaOrCpp(templateCode)) {
                templateCode = null;
            }
        }

        int difficulty = parseDifficulty(n.get("difficulty"));
        int timeLimitMs = clamp(parseInt(n, 2000, "timeLimitMs", "time_limit_ms"), 200, 10_000);
        int memoryLimitMb = clamp(parseInt(n, 256, "memoryLimitMb", "memory_limit_mb"), 32, 1024);

        JsonNode tcArr = n.has("testcases") ? n.get("testcases")
                : (n.has("cases") ? n.get("cases") : n.get("samples"));
        List<QuestionImportDtos.ExtractedOjTestcase> cases = new ArrayList<>();
        if (tcArr != null && tcArr.isArray()) {
            for (JsonNode tc : tcArr) {
                if (tc == null || !tc.isObject()) continue;
                String in = normalizeNewlines(readTextOrEmpty(tc, "inputData", "input_data", "input"));
                String out = normalizeNewlines(readTextOrEmpty(tc, "expectedOutput", "expected_output", "output"));
                if (out.trim().isEmpty()) {
                    continue;
                }
                boolean sample = parseBool(tc, "sample", "isSample", "is_sample");
                cases.add(new QuestionImportDtos.ExtractedOjTestcase(in, out, sample));
                if (cases.size() >= 30) break;
            }
        }
        if (cases.isEmpty()) {
            throw new IllegalArgumentException("缺少有效测试用例（期望输出为空）");
        }
        if (cases.stream().noneMatch(QuestionImportDtos.ExtractedOjTestcase::isSample)) {
            cases.get(0).setSample(true);
            warnings.add("《" + title + "》未标注示例用例，已默认将第 1 条设为示例用例");
        }

        return new QuestionImportDtos.ExtractedOjProblem(
                title, description, templateCode, difficulty, timeLimitMs, memoryLimitMb, cases);
    }

    private static boolean looksLikeJavaOrCpp(String code) {
        String lower = code.toLowerCase(Locale.ROOT);
        return lower.contains("public class ")
                || lower.contains("import java.")
                || lower.contains("#include <iostream>")
                || lower.contains("using namespace std");
    }

    private static String stripThinkAndFences(String raw) {
        String s = THINK_BLOCK.matcher(raw).replaceAll("").trim();
        Matcher fm = CODE_FENCE.matcher(s);
        if (fm.find()) {
            return fm.group(1).trim();
        }
        int firstObj = s.indexOf('{');
        int firstArr = s.indexOf('[');
        int start = -1;
        if (firstObj >= 0 && firstArr >= 0) start = Math.min(firstObj, firstArr);
        else if (firstObj >= 0) start = firstObj;
        else if (firstArr >= 0) start = firstArr;

        if (start >= 0) {
            char open = s.charAt(start);
            char close = open == '{' ? '}' : ']';
            int end = s.lastIndexOf(close);
            if (end > start) {
                return s.substring(start, end + 1).trim();
            }
        }
        return s;
    }

    private static JsonNode parseJsonTree(String cleaned) {
        try {
            return MAPPER.readTree(cleaned);
        } catch (Exception e) {
            throw new QuestionImportException("AI 返回的编程题 JSON 格式异常，请重试或换更强模型：" + e.getMessage(), e);
        }
    }

    private static String readText(JsonNode node, String... keys) {
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v != null && !v.isNull() && v.isTextual()) {
                return v.asText();
            }
        }
        return null;
    }

    private static String readTextOrEmpty(JsonNode node, String... keys) {
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v != null && !v.isNull()) {
                return v.isTextual() ? v.asText() : v.toString();
            }
        }
        return "";
    }

    private static int parseInt(JsonNode node, int fallback, String... keys) {
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v == null || v.isNull()) continue;
            if (v.isNumber()) return v.asInt();
            if (v.isTextual()) {
                Matcher m = FIRST_INT.matcher(v.asText());
                if (m.find()) {
                    try {
                        return Integer.parseInt(m.group(1));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return fallback;
    }

    private static boolean parseBool(JsonNode node, String... keys) {
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v == null || v.isNull()) continue;
            if (v.isBoolean()) return v.asBoolean();
            if (v.isNumber()) return v.asInt() == 1;
            if (v.isTextual()) {
                String s = v.asText().trim().toLowerCase(Locale.ROOT);
                return "true".equals(s) || "1".equals(s) || "yes".equals(s) || "是".equals(s);
            }
        }
        return false;
    }

    private static int parseDifficulty(JsonNode node) {
        if (node == null || node.isNull()) return 1;
        if (node.isNumber()) {
            int d = node.asInt();
            return (d >= 1 && d <= 3) ? d : 1;
        }
        String s = node.asText("").trim().toLowerCase(Locale.ROOT);
        if (s.contains("难") || s.contains("hard") || "3".equals(s)) return 3;
        if (s.contains("中") || s.contains("medium") || "2".equals(s)) return 2;
        return 1;
    }

    private static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    private static String normalizeNewlines(String s) {
        return s.replace("\r\n", "\n").replace("\r", "\n");
    }
}
