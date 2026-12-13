package org.leon.practicemodule.oj.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.oj.pojo.OjManageRequests;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 编程题模板文件解析器（无状态，纯规则解析，支持 .json 与 .md）。
 */
@Component
public class OjDocumentParser {

    public static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    public static final int MAX_PROBLEMS_PER_FILE = 50;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern MD_PROBLEM_HEADER = Pattern.compile(
            "(?m)^##\\s+(?:题目\\s*[：:]\\s*|\\d+[\\.、\\)]\\s*)?(.+?)\\s*$");
    private static final Pattern MD_SUBSECTION = Pattern.compile("(?m)^###\\s+(.+?)\\s*$");
    private static final Pattern FENCED_BLOCK = Pattern.compile("(?s)```[^\\n]*\\n(.*?)```");
    private static final Pattern INLINE_META = Pattern.compile(
            "^(?:[-*]\\s*)?(难度|时间限制|内存限制|difficulty|timeLimitMs|memoryLimitMb)\\s*[：:]\\s*(.+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FIRST_INT = Pattern.compile("(\\d+)");

    public record ParsedOjBatch(
            String fileType,
            int totalBlocks,
            List<OjManageRequests.SaveOjProblemReq> problems,
            List<String> warnings
    ) {
    }

    public ParsedOjBatch parse(byte[] bytes, String fileName) {
        if (bytes == null || bytes.length == 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "上传的文件为空");
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "文件大小超过 5MB 上限");
        }
        String ext = extensionOf(fileName);
        if (!"json".equals(ext) && !"md".equals(ext) && !"markdown".equals(ext)) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST,
                    "编程题模板导入仅支持 .json / .md 文件，当前为 ." + (ext.isEmpty() ? "无扩展名" : ext));
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        text = text.replace("\r\n", "\n").replace("\r", "\n");
        if ("json".equals(ext)) {
            return parseJson(text);
        }
        return parseMarkdown(text);
    }

    ParsedOjBatch parseJson(String text) {
        JsonNode root;
        try {
            root = MAPPER.readTree(text);
        } catch (Exception e) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "JSON 格式解析失败：" + e.getMessage());
        }
        List<JsonNode> nodes = new ArrayList<>();
        if (root.isArray()) {
            root.forEach(nodes::add);
        } else if (root.isObject()) {
            if (root.has("problems") && root.get("problems").isArray()) {
                root.get("problems").forEach(nodes::add);
            } else if (root.has("items") && root.get("items").isArray()) {
                root.get("items").forEach(nodes::add);
            } else if (root.has("title")) {
                nodes.add(root);
            }
        }
        if (nodes.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST,
                    "未在 JSON 中找到题目数组（支持单题对象、数组或 { \"problems\": [...] }）");
        }

        List<OjManageRequests.SaveOjProblemReq> problems = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int totalBlocks = nodes.size();
        if (totalBlocks > MAX_PROBLEMS_PER_FILE) {
            warnings.add("文件包含 " + totalBlocks + " 道编程题，已截取前 " + MAX_PROBLEMS_PER_FILE + " 道导入");
            nodes = nodes.subList(0, MAX_PROBLEMS_PER_FILE);
        }

        for (int i = 0; i < nodes.size(); i++) {
            JsonNode n = nodes.get(i);
            if (n == null || !n.isObject()) {
                warnings.add("第 " + (i + 1) + " 项不是合法对象，已跳过");
                continue;
            }
            OjManageRequests.SaveOjProblemReq req = new OjManageRequests.SaveOjProblemReq();
            req.setTitle(readText(n, "title", "name"));
            req.setDescription(readText(n, "description", "content", "statement"));
            req.setTemplateCode(readText(n, "templateCode", "template_code", "starterCode"));
            req.setDifficulty(parseDifficulty(n.get("difficulty")));
            req.setTimeLimitMs(parseIntField(n, OjProblemValidator.DEFAULT_TIME_MS, "timeLimitMs", "time_limit_ms"));
            req.setMemoryLimitMb(parseIntField(n, OjProblemValidator.DEFAULT_MEMORY_MB, "memoryLimitMb", "memory_limit_mb"));
            req.setStatus(1);

            List<OjManageRequests.TestcaseInput> cases = new ArrayList<>();
            JsonNode tcArr = n.has("testcases") ? n.get("testcases")
                    : (n.has("cases") ? n.get("cases") : n.get("samples"));
            if (tcArr != null && tcArr.isArray()) {
                for (JsonNode tc : tcArr) {
                    if (tc == null || !tc.isObject()) continue;
                    OjManageRequests.TestcaseInput input = new OjManageRequests.TestcaseInput();
                    input.setInputData(readTextOrEmpty(tc, "inputData", "input_data", "input"));
                    input.setExpectedOutput(readTextOrEmpty(tc, "expectedOutput", "expected_output", "output"));
                    input.setSample(parseBoolField(tc, "sample", "isSample", "is_sample"));
                    cases.add(input);
                }
            }
            req.setTestcases(cases);
            problems.add(req);
        }
        return new ParsedOjBatch("json", totalBlocks, problems, warnings);
    }

    ParsedOjBatch parseMarkdown(String text) {
        List<int[]> matches = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        Matcher m = MD_PROBLEM_HEADER.matcher(text);
        while (m.find()) {
            matches.add(new int[]{m.start(), m.end()});
            titles.add(m.group(1).trim());
        }
        if (matches.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST,
                    "Markdown 中未识别到题目标题（请使用 `## 题目：标题` 开头，可下载示例模板参考）");
        }

        List<OjManageRequests.SaveOjProblemReq> problems = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int totalBlocks = matches.size();
        int limit = Math.min(totalBlocks, MAX_PROBLEMS_PER_FILE);
        if (totalBlocks > MAX_PROBLEMS_PER_FILE) {
            warnings.add("Markdown 包含 " + totalBlocks + " 道编程题，已截取前 " + MAX_PROBLEMS_PER_FILE + " 道导入");
        }

        for (int i = 0; i < limit; i++) {
            int bodyStart = matches.get(i)[1];
            int bodyEnd = (i + 1 < matches.size()) ? matches.get(i + 1)[0] : text.length();
            String body = text.substring(bodyStart, bodyEnd).trim();
            // 去掉末尾题目分隔线 ---
            body = body.replaceAll("(?m)^---+\\s*$", "").trim();
            OjManageRequests.SaveOjProblemReq req = parseSingleMarkdownProblem(titles.get(i), body, i + 1, warnings);
            if (req != null) {
                problems.add(req);
            }
        }
        return new ParsedOjBatch("md", totalBlocks, problems, warnings);
    }

    private OjManageRequests.SaveOjProblemReq parseSingleMarkdownProblem(
            String title, String body, int indexOneBased, List<String> warnings) {
        OjManageRequests.SaveOjProblemReq req = new OjManageRequests.SaveOjProblemReq();
        req.setTitle(title);
        req.setDifficulty(1);
        req.setTimeLimitMs(OjProblemValidator.DEFAULT_TIME_MS);
        req.setMemoryLimitMb(OjProblemValidator.DEFAULT_MEMORY_MB);
        req.setStatus(1);

        List<int[]> subPositions = new ArrayList<>();
        List<String> subNames = new ArrayList<>();
        Matcher sm = MD_SUBSECTION.matcher(body);
        while (sm.find()) {
            subPositions.add(new int[]{sm.start(), sm.end()});
            subNames.add(sm.group(1).trim());
        }

        String preamble = subPositions.isEmpty() ? body : body.substring(0, subPositions.get(0)[0]);
        StringBuilder descBuilder = new StringBuilder();
        parseMetaLines(preamble, req, descBuilder);

        List<OjManageRequests.TestcaseInput> cases = new ArrayList<>();
        for (int i = 0; i < subPositions.size(); i++) {
            String sectionTitle = subNames.get(i);
            int sStart = subPositions.get(i)[1];
            int sEnd = (i + 1 < subPositions.size()) ? subPositions.get(i + 1)[0] : body.length();
            String content = body.substring(sStart, sEnd).trim();
            String lower = sectionTitle.toLowerCase(Locale.ROOT);

            if (sectionTitle.contains("模板") || lower.contains("template")) {
                Matcher bm = FENCED_BLOCK.matcher(content);
                req.setTemplateCode(bm.find() ? bm.group(1) : content);
            } else if (sectionTitle.contains("隐藏") || lower.contains("hidden")) {
                extractTestcasePairs(content, false, cases, indexOneBased, warnings);
            } else if (sectionTitle.contains("示例") || sectionTitle.contains("样例")
                    || sectionTitle.contains("用例") || lower.contains("sample") || lower.contains("testcase")) {
                boolean isSample = !sectionTitle.contains("评测") && !lower.contains("judge");
                extractTestcasePairs(content, isSample, cases, indexOneBased, warnings);
            } else {
                // 题目描述 / 输入格式 / 输出格式 / 数据范围 等均并入 Markdown 题面
                if (!descBuilder.isEmpty()) {
                    descBuilder.append("\n\n");
                }
                if (!sectionTitle.contains("题目描述") && !lower.equals("description")) {
                    descBuilder.append("### ").append(sectionTitle).append("\n\n");
                }
                descBuilder.append(content);
            }
        }

        req.setDescription(descBuilder.toString().trim());
        req.setTestcases(cases);
        return req;
    }

    private void parseMetaLines(String preamble, OjManageRequests.SaveOjProblemReq req, StringBuilder descOut) {
        String[] lines = preamble.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (!descOut.isEmpty()) descOut.append('\n');
                continue;
            }
            Matcher mm = INLINE_META.matcher(trimmed);
            if (mm.matches()) {
                String key = mm.group(1).toLowerCase(Locale.ROOT);
                String val = mm.group(2).trim();
                if (key.equals("难度") || key.equals("difficulty")) {
                    req.setDifficulty(parseDifficultyText(val));
                } else if (key.equals("时间限制") || key.equals("timelimitms")) {
                    Integer ms = parseFirstInt(val);
                    if (ms != null) req.setTimeLimitMs(ms);
                } else if (key.equals("内存限制") || key.equals("memorylimitmb")) {
                    Integer mb = parseFirstInt(val);
                    if (mb != null) req.setMemoryLimitMb(mb);
                }
            } else {
                if (!descOut.isEmpty()) descOut.append('\n');
                descOut.append(line);
            }
        }
    }

    private void extractTestcasePairs(String sectionContent,
                                      boolean sample,
                                      List<OjManageRequests.TestcaseInput> out,
                                      int problemIndex,
                                      List<String> warnings) {
        List<String> blocks = new ArrayList<>();
        Matcher fm = FENCED_BLOCK.matcher(sectionContent);
        while (fm.find()) {
            blocks.add(fm.group(1));
        }
        if (blocks.size() < 2) {
            warnings.add("第 " + problemIndex + " 题" + (sample ? "示例" : "隐藏")
                    + "用例区未找到成对的输入/输出代码块，已跳过该区");
            return;
        }
        if (blocks.size() % 2 != 0) {
            warnings.add("第 " + problemIndex + " 题" + (sample ? "示例" : "隐藏")
                    + "用例区代码块数量为奇数，已忽略末尾未配对代码块");
        }
        for (int i = 0; i + 1 < blocks.size(); i += 2) {
            OjManageRequests.TestcaseInput tc = new OjManageRequests.TestcaseInput();
            tc.setInputData(blocks.get(i));
            tc.setExpectedOutput(blocks.get(i + 1));
            tc.setSample(sample);
            out.add(tc);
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

    private static int parseIntField(JsonNode node, int fallback, String... keys) {
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v == null || v.isNull()) continue;
            if (v.isNumber()) return v.asInt();
            if (v.isTextual()) {
                Integer parsed = parseFirstInt(v.asText());
                if (parsed != null) return parsed;
            }
        }
        return fallback;
    }

    private static boolean parseBoolField(JsonNode node, String... keys) {
        for (String k : keys) {
            JsonNode v = node.get(k);
            if (v == null || v.isNull()) continue;
            if (v.isBoolean()) return v.asBoolean();
            if (v.isNumber()) return v.asInt() == 1;
            if (v.isTextual()) {
                String s = v.asText().trim().toLowerCase(Locale.ROOT);
                return "1".equals(s) || "true".equals(s) || "yes".equals(s) || "是".equals(s);
            }
        }
        return false;
    }

    private static int parseDifficulty(JsonNode node) {
        if (node == null || node.isNull()) return 1;
        if (node.isNumber()) {
            int n = node.asInt();
            return (n >= 1 && n <= 3) ? n : 1;
        }
        return parseDifficultyText(node.asText());
    }

    private static int parseDifficultyText(String raw) {
        if (raw == null) return 1;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.contains("难") || s.contains("hard") || "3".equals(s)) return 3;
        if (s.contains("中") || s.contains("medium") || "2".equals(s)) return 2;
        return 1;
    }

    private static Integer parseFirstInt(String raw) {
        if (raw == null) return null;
        Matcher m = FIRST_INT.matcher(raw);
        if (!m.find()) return null;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static String extensionOf(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "";
        return fileName.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
    }
}
