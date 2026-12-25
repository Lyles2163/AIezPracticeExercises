package org.leon.aimodule.questionimport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析并严格规范化大模型输出的题目 JSON。
 * 保证每道产出的 {@link QuestionImportDtos.ExtractedQuestion} 均符合
 * PracticeModule {@code QuestionPayloadValidator} 的入库口径。
 */
@Component
public class AiQuestionExtractionParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern THINK_BLOCK = Pattern.compile("(?is)<think>.*?</think>");
    private static final Pattern OUTER_JSON_FENCE = Pattern.compile("(?s)^```(?:json)?[ \\t]*\\r?\\n(.*)\\r?\\n```[ \\t]*$");
    private static final Pattern EMBEDDED_JSON_FENCE = Pattern.compile("(?s)```json[ \\t]*\\r?\\n(.*)\\r?\\n```");
    private static final Pattern OPTION_PREFIX = Pattern.compile("^([A-Ha-h])[\\.、:：)\\）]\\s*");
    private static final Pattern BASE64_IMAGE_DATA_URI = Pattern.compile(
            "data:image/[a-z0-9.+-]+;base64,", Pattern.CASE_INSENSITIVE);

    public record ParseOutcome(
            String suggestedSubjectName,
            List<QuestionImportDtos.ExtractedQuestion> questions,
            List<String> warnings
    ) {
    }

    public ParseOutcome parse(String rawModelOutput, String fallbackSubjectName) {
        if (rawModelOutput == null || rawModelOutput.isBlank()) {
            throw new QuestionImportException("AI 模型返回为空，未能提取出题目");
        }
        String cleaned = stripThinkAndFences(rawModelOutput);
        JsonNode root = parseJsonTree(cleaned);

        String suggestedName = fallbackSubjectName;
        JsonNode arrayNode;
        if (root.isObject()) {
            JsonNode nameNode = root.path("suggestedSubjectName");
            if (!nameNode.isTextual() || nameNode.asText().isBlank()) {
                nameNode = root.path("subjectName");
            }
            if (nameNode.isTextual() && !nameNode.asText().isBlank()) {
                suggestedName = trimTo(nameNode.asText(), 64);
            }
            arrayNode = root.path("questions");
            if (!arrayNode.isArray()) {
                arrayNode = root.path("items");
            }
        } else if (root.isArray()) {
            arrayNode = root;
        } else {
            throw new QuestionImportException("AI 输出不是合法的题目 JSON 结构");
        }

        if (arrayNode == null || !arrayNode.isArray() || arrayNode.isEmpty()) {
            throw new QuestionImportException("AI 未能从文档中识别或生成任何题目");
        }

        List<QuestionImportDtos.ExtractedQuestion> valid = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (int i = 0; i < arrayNode.size(); i++) {
            JsonNode item = arrayNode.get(i);
            try {
                valid.add(normalizeOne(item));
            } catch (IllegalArgumentException e) {
                warnings.add("已跳过第 " + (i + 1) + " 题：" + e.getMessage());
            }
        }

        if (valid.isEmpty()) {
            String detail = warnings.isEmpty()
                    ? "未能解析出符合题库规范的题目"
                    : String.join("；", warnings.stream().limit(3).toList());
            throw new QuestionImportException("题目规范化失败：" + detail);
        }

        return new ParseOutcome(
                suggestedName == null || suggestedName.isBlank() ? "AI 智能题库" : suggestedName,
                valid,
                warnings
        );
    }

    private QuestionImportDtos.ExtractedQuestion normalizeOne(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("题目条目不是对象");
        }
        int type = resolveType(node.get("type"));
        String title = textOf(node.get("title"));
        if (title.isEmpty()) {
            title = textOf(node.get("stem"));
        }
        if (title.isEmpty()) {
            throw new IllegalArgumentException("题干为空");
        }
        rejectBase64Image(title, "题干");

        JsonNode answerSource = node.has("answerJson") && !node.get("answerJson").isNull()
                ? node.get("answerJson")
                : node.get("answer");

        List<QuestionImportDtos.ExtractedOption> options = List.of();
        String canonicalAnswerJson;

        if (type == 1 || type == 2) {
            LinkedHashMap<String, String> optMap = normalizeOptions(node.get("options"));
            if (optMap.size() < 2) {
                throw new IllegalArgumentException("选择题选项少于 2 个");
            }
            List<QuestionImportDtos.ExtractedOption> optList = new ArrayList<>(optMap.size());
            for (Map.Entry<String, String> e : optMap.entrySet()) {
                optList.add(new QuestionImportDtos.ExtractedOption(e.getKey(), e.getValue()));
            }
            options = optList;
            canonicalAnswerJson = normalizeChoiceAnswer(type, answerSource, optMap.keySet());
        } else if (type == 3) {
            canonicalAnswerJson = normalizeJudgeAnswer(answerSource);
        } else if (type == 4) {
            canonicalAnswerJson = normalizeBlankAnswer(answerSource);
        } else {
            canonicalAnswerJson = normalizeEssayAnswer(answerSource);
        }

        String analysis = textOf(node.get("analysis"));
        if (analysis.isEmpty()) {
            analysis = textOf(node.get("explanation"));
        }
        rejectBase64Image(analysis, "解析");
        for (QuestionImportDtos.ExtractedOption opt : options) {
            rejectBase64Image(opt.getContent(), "选项 " + opt.getOptionKey());
        }

        int difficulty = resolveDifficulty(node.get("difficulty"));
        List<String> tags = normalizeTags(node.get("tags"));

        return new QuestionImportDtos.ExtractedQuestion(
                type, title, options, canonicalAnswerJson, analysis, difficulty, tags);
    }

    private static int resolveType(JsonNode n) {
        if (n == null || n.isNull()) {
            return 1;
        }
        if (n.isInt() || n.isLong()) {
            int v = n.asInt();
            if (v >= 1 && v <= 5) {
                return v;
            }
        }
        String s = n.asText("").trim().toLowerCase(Locale.ROOT);
        if (s.equals("1") || s.contains("单选") || s.equals("single")) return 1;
        if (s.equals("2") || s.contains("多选") || s.equals("multi") || s.equals("multiple")) return 2;
        if (s.equals("3") || s.contains("判断") || s.equals("judge") || s.equals("boolean")) return 3;
        if (s.equals("4") || s.contains("填空") || s.equals("blank") || s.equals("fill")) return 4;
        if (s.equals("5") || s.contains("简答") || s.contains("问答") || s.equals("essay")) return 5;
        throw new IllegalArgumentException("无法识别题型：" + s);
    }

    private static LinkedHashMap<String, String> normalizeOptions(JsonNode raw) {
        if (raw == null || !raw.isArray()) {
            throw new IllegalArgumentException("选择题缺少选项数组");
        }
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        char nextLetter = 'A';
        for (JsonNode item : raw) {
            if (nextLetter > 'H') {
                break;
            }
            String key = null;
            String content = null;
            if (item.isObject()) {
                String rk = textOf(item.get("optionKey"));
                if (rk.isEmpty()) {
                    rk = textOf(item.get("key"));
                }
                if (rk.isEmpty()) {
                    rk = textOf(item.get("label"));
                }
                content = textOf(item.get("content"));
                if (content.isEmpty()) {
                    content = textOf(item.get("text"));
                }
                if (!rk.isEmpty()) {
                    String upper = rk.trim().toUpperCase(Locale.ROOT);
                    if (upper.matches("[A-H]")) {
                        key = upper;
                    }
                }
            } else if (item.isTextual()) {
                String line = item.asText().trim();
                Matcher m = OPTION_PREFIX.matcher(line);
                if (m.find()) {
                    key = m.group(1).toUpperCase(Locale.ROOT);
                    content = line.substring(m.end()).trim();
                } else {
                    content = line;
                }
            }
            if (content == null || content.isBlank()) {
                continue;
            }
            // 清理选项内容里偶发重复的 "A. " 前缀
            Matcher dupPrefix = OPTION_PREFIX.matcher(content);
            if (dupPrefix.find() && key != null && dupPrefix.group(1).equalsIgnoreCase(key)) {
                content = content.substring(dupPrefix.end()).trim();
            }
            if (key == null || map.containsKey(key)) {
                while (nextLetter <= 'H' && map.containsKey(String.valueOf(nextLetter))) {
                    nextLetter++;
                }
                if (nextLetter > 'H') {
                    break;
                }
                key = String.valueOf(nextLetter++);
            }
            if (!content.isBlank()) {
                map.put(key, content);
            }
        }
        return map;
    }

    private static String normalizeChoiceAnswer(int type, JsonNode raw, Set<String> validKeys) {
        if (raw == null || raw.isNull()) {
            throw new IllegalArgumentException("选择题缺少答案");
        }
        JsonNode unwrapped = unwrapNestedJson(raw);
        Set<String> keys = new LinkedHashSet<>();

        if (unwrapped.isArray()) {
            for (JsonNode el : unwrapped) {
                extractLetters(el.asText(""), validKeys, keys);
            }
        } else if (unwrapped.isTextual()) {
            extractLetters(unwrapped.asText(""), validKeys, keys);
        }

        if (keys.isEmpty()) {
            throw new IllegalArgumentException("选择题答案不在选项 " + validKeys + " 中");
        }
        if (type == 1) {
            return toJson(keys.iterator().next());
        }
        List<String> sorted = keys.stream().sorted().toList();
        return toJson(sorted);
    }

    private static void extractLetters(String s, Set<String> validKeys, Set<String> out) {
        String upper = s.toUpperCase(Locale.ROOT);
        for (int i = 0; i < upper.length(); i++) {
            char c = upper.charAt(i);
            if (c >= 'A' && c <= 'H') {
                String k = String.valueOf(c);
                if (validKeys.contains(k)) {
                    out.add(k);
                }
            }
        }
    }

    private static String normalizeJudgeAnswer(JsonNode raw) {
        if (raw == null || raw.isNull()) {
            throw new IllegalArgumentException("判断题缺少答案");
        }
        JsonNode unwrapped = unwrapNestedJson(raw);
        if (unwrapped.isBoolean()) {
            return unwrapped.booleanValue() ? "true" : "false";
        }
        String s = unwrapped.asText("").trim().toLowerCase(Locale.ROOT);
        if (Set.of("true", "t", "1", "正确", "对", "是", "√", "yes").contains(s)) {
            return "true";
        }
        if (Set.of("false", "f", "0", "错误", "错", "否", "×", "no").contains(s)) {
            return "false";
        }
        throw new IllegalArgumentException("判断题答案无法识别：" + s);
    }

    private static String normalizeBlankAnswer(JsonNode raw) {
        if (raw == null || raw.isNull()) {
            throw new IllegalArgumentException("填空题缺少答案");
        }
        JsonNode unwrapped = unwrapNestedJson(raw);
        List<Object> slots = new ArrayList<>();
        if (unwrapped.isArray()) {
            for (JsonNode item : unwrapped) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    slots.add(item.asText().trim());
                } else if (item.isArray() && !item.isEmpty()) {
                    List<String> alts = new ArrayList<>();
                    for (JsonNode alt : item) {
                        if (alt.isTextual() && !alt.asText().isBlank()) {
                            alts.add(alt.asText().trim());
                        }
                    }
                    if (!alts.isEmpty()) {
                        slots.add(alts.size() == 1 ? alts.get(0) : alts);
                    }
                }
            }
        } else if (unwrapped.isTextual() && !unwrapped.asText().isBlank()) {
            for (String part : unwrapped.asText().split("[；;\\n]")) {
                if (!part.isBlank()) {
                    slots.add(part.trim());
                }
            }
        }
        if (slots.isEmpty()) {
            throw new IllegalArgumentException("填空题答案为空");
        }
        return toJson(slots);
    }

    private static String normalizeEssayAnswer(JsonNode raw) {
        if (raw == null || raw.isNull()) {
            throw new IllegalArgumentException("简答题缺少参考答案");
        }
        JsonNode unwrapped = unwrapNestedJson(raw);
        String text;
        if (unwrapped.isTextual()) {
            text = unwrapped.asText().trim();
        } else if (unwrapped.isArray()) {
            List<String> lines = new ArrayList<>();
            for (JsonNode el : unwrapped) {
                String t = el.asText("").trim();
                if (!t.isEmpty()) {
                    lines.add(t);
                }
            }
            text = String.join("\n", lines);
        } else {
            text = unwrapped.toString().trim();
        }
        if (text.isBlank()) {
            throw new IllegalArgumentException("简答题参考答案为空");
        }
        return toJson(text);
    }

    private static JsonNode unwrapNestedJson(JsonNode node) {
        if (!node.isTextual()) {
            return node;
        }
        String t = node.asText().trim();
        if (t.isEmpty()) {
            return node;
        }
        char c = t.charAt(0);
        if (c == '"' || c == '[' || c == '{' || "true".equals(t) || "false".equals(t)) {
            try {
                return MAPPER.readTree(t);
            } catch (Exception ignored) {
                return node;
            }
        }
        return node;
    }

    private static int resolveDifficulty(JsonNode n) {
        if (n == null || n.isNull()) {
            return 2;
        }
        if (n.isInt() || n.isLong()) {
            int d = n.asInt();
            return d < 1 ? 1 : Math.min(d, 3);
        }
        String s = n.asText("").trim();
        if (s.contains("简单") || s.equalsIgnoreCase("easy") || s.equals("1")) return 1;
        if (s.contains("困难") || s.contains("难") || s.equalsIgnoreCase("hard") || s.equals("3")) return 3;
        return 2;
    }

    private static List<String> normalizeTags(JsonNode n) {
        if (n == null || !n.isArray()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode item : n) {
            if (seen.size() >= 6) {
                break;
            }
            String t = item.asText("").trim();
            if (!t.isEmpty()) {
                seen.add(trimTo(t, 32));
            }
        }
        return new ArrayList<>(seen);
    }

    private static String stripThinkAndFences(String raw) {
        String s = THINK_BLOCK.matcher(raw).replaceAll("").trim();
        // 已是裸 JSON（对象或数组）时，绝不匹配内部字符串里的 Markdown 代码围栏（如题干中的 ```python）
        if (s.startsWith("{") || s.startsWith("[")) {
            return s;
        }
        // 贪婪匹配最外层围栏，确保题干/解析内嵌的 ```lang ... ``` 不会被提前截断
        Matcher outer = OUTER_JSON_FENCE.matcher(s);
        if (outer.matches()) {
            return outer.group(1).trim();
        }
        Matcher embedded = EMBEDDED_JSON_FENCE.matcher(s);
        if (embedded.find()) {
            return embedded.group(1).trim();
        }
        return s;
    }

    private static JsonNode parseJsonTree(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (Exception ignored) {
            // 模型偶发在 JSON 前后附加说明文字，尝试截取最外层 {...} 或 [...]
            int objStart = text.indexOf('{');
            int objEnd = text.lastIndexOf('}');
            int arrStart = text.indexOf('[');
            int arrEnd = text.lastIndexOf(']');

            String candidate = null;
            if (objStart >= 0 && objEnd > objStart && (arrStart < 0 || objStart < arrStart)) {
                candidate = text.substring(objStart, objEnd + 1);
            } else if (arrStart >= 0 && arrEnd > arrStart) {
                candidate = text.substring(arrStart, arrEnd + 1);
            }
            if (candidate != null) {
                try {
                    return MAPPER.readTree(candidate);
                } catch (Exception e) {
                    throw new QuestionImportException("AI 返回的 JSON 无法解析，请重新识别或更换模型", e);
                }
            }
            throw new QuestionImportException("AI 返回内容不包含合法 JSON，请重试或更换模型");
        }
    }

    private static void rejectBase64Image(String value, String fieldLabel) {
        if (value != null && !value.isEmpty() && BASE64_IMAGE_DATA_URI.matcher(value).find()) {
            throw new IllegalArgumentException(fieldLabel + "禁止内嵌 Base64 图片，请改为外链图片地址或 MinIO 资源路径");
        }
    }

    private static String textOf(JsonNode n) {
        return n == null || n.isNull() ? "" : n.asText("").trim();
    }

    private static String trimTo(String s, int max) {
        String t = s == null ? "" : s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    private static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }
}
