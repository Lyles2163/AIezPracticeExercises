package org.leon.practicemodule.oj.parse;

import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.oj.pojo.OjManageRequests;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 个人编程题入库校验与规范化器。
 * 保证每道入库的编程题拥有合法题面、安全时空限制与至少 1 条有效测试用例。
 */
@Component
public class OjProblemValidator {

    public static final int MAX_TITLE_LEN = 128;
    public static final int MAX_DESCRIPTION_BYTES = 64 * 1024;
    public static final int MAX_TEMPLATE_BYTES = 32 * 1024;
    public static final int MAX_TESTCASES = 50;
    public static final int MAX_CASE_BYTES = 256 * 1024;
    public static final int MIN_TIME_MS = 200;
    public static final int MAX_TIME_MS = 10_000;
    public static final int DEFAULT_TIME_MS = 2_000;
    public static final int MIN_MEMORY_MB = 32;
    public static final int MAX_MEMORY_MB = 1024;
    public static final int DEFAULT_MEMORY_MB = 256;

    public record NormalizedTestcase(int seq, String inputData, String expectedOutput, boolean sample) {
    }

    public record NormalizedProblem(
            long subjectId,
            String title,
            String description,
            String templateCode,
            int difficulty,
            int timeLimitMs,
            int memoryLimitMb,
            int status,
            List<NormalizedTestcase> testcases
    ) {
    }

    public NormalizedProblem validateAndNormalize(OjManageRequests.SaveOjProblemReq req) {
        if (req == null) {
            throw bad("请求体不能为空");
        }
        String title = req.getTitle() == null ? "" : req.getTitle().trim();
        if (title.isEmpty()) {
            throw bad("题目标题不能为空");
        }
        if (title.length() > MAX_TITLE_LEN) {
            throw bad("题目标题不能超过 " + MAX_TITLE_LEN + " 字");
        }

        String description = req.getDescription() == null ? "" : normalizeNewlines(req.getDescription()).trim();
        if (description.isEmpty()) {
            throw bad("题目描述不能为空");
        }
        if (utf8Bytes(description) > MAX_DESCRIPTION_BYTES) {
            throw bad("题目描述超过 64KB 上限");
        }

        String templateCode = req.getTemplateCode();
        if (templateCode != null) {
            templateCode = normalizeNewlines(templateCode);
            if (templateCode.isBlank()) {
                templateCode = null;
            } else if (utf8Bytes(templateCode) > MAX_TEMPLATE_BYTES) {
                throw bad("初始代码模板超过 32KB 上限");
            }
        }

        int difficulty = req.getDifficulty() == null ? 1 : req.getDifficulty();
        if (difficulty < 1 || difficulty > 3) {
            throw bad("难度只能是 1(简单) / 2(中等) / 3(困难)");
        }

        int timeLimitMs = req.getTimeLimitMs() == null ? DEFAULT_TIME_MS : req.getTimeLimitMs();
        if (timeLimitMs < MIN_TIME_MS || timeLimitMs > MAX_TIME_MS) {
            throw bad("时间限制必须在 " + MIN_TIME_MS + "ms ~ " + MAX_TIME_MS + "ms 之间");
        }

        int memoryLimitMb = req.getMemoryLimitMb() == null ? DEFAULT_MEMORY_MB : req.getMemoryLimitMb();
        if (memoryLimitMb < MIN_MEMORY_MB || memoryLimitMb > MAX_MEMORY_MB) {
            throw bad("内存限制必须在 " + MIN_MEMORY_MB + "MB ~ " + MAX_MEMORY_MB + "MB 之间");
        }

        int status = req.getStatus() == null ? 1 : req.getStatus();
        if (status != 0 && status != 1) {
            throw bad("题目状态只能是 1(启用) 或 0(下架)");
        }

        long subjectId = req.getSubjectId() == null || req.getSubjectId() < 0 ? 0L : req.getSubjectId();

        List<OjManageRequests.TestcaseInput> rawCases = req.getTestcases();
        if (rawCases == null || rawCases.isEmpty()) {
            throw bad("请至少配置 1 条测试用例");
        }
        if (rawCases.size() > MAX_TESTCASES) {
            throw bad("单题最多支持 " + MAX_TESTCASES + " 条测试用例");
        }

        List<NormalizedTestcase> normalizedCases = new ArrayList<>(rawCases.size());
        boolean anySample = false;
        for (int i = 0; i < rawCases.size(); i++) {
            OjManageRequests.TestcaseInput c = rawCases.get(i);
            if (c == null) {
                throw bad("第 " + (i + 1) + " 条测试用例不能为空");
            }
            String input = c.getInputData() == null ? "" : normalizeNewlines(c.getInputData());
            String output = c.getExpectedOutput() == null ? "" : normalizeNewlines(c.getExpectedOutput());
            if (output.trim().isEmpty()) {
                throw bad("第 " + (i + 1) + " 条测试用例的期望输出不能为空");
            }
            if (utf8Bytes(input) > MAX_CASE_BYTES || utf8Bytes(output) > MAX_CASE_BYTES) {
                throw bad("第 " + (i + 1) + " 条测试用例输入或输出超过 256KB 上限");
            }
            boolean isSample = Boolean.TRUE.equals(c.getSample());
            if (isSample) {
                anySample = true;
            }
            normalizedCases.add(new NormalizedTestcase(i + 1, input, output, isSample));
        }

        // 若全部未显式标记示例用例，默认将第 1 条提升为示例用例，便于前端展示
        if (!anySample && !normalizedCases.isEmpty()) {
            NormalizedTestcase first = normalizedCases.get(0);
            normalizedCases.set(0, new NormalizedTestcase(first.seq(), first.inputData(), first.expectedOutput(), true));
        }

        return new NormalizedProblem(
                subjectId,
                title,
                description,
                templateCode,
                difficulty,
                timeLimitMs,
                memoryLimitMb,
                status,
                normalizedCases
        );
    }

    private static String normalizeNewlines(String s) {
        return s.replace("\r\n", "\n").replace("\r", "\n");
    }

    private static int utf8Bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }

    private static PracticeException bad(String msg) {
        return new PracticeException(PracticeErrorCode.BAD_REQUEST, msg);
    }
}
