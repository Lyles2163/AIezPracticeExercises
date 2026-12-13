package org.leon.practicemodule.oj.parse;

import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** 生成标准编程题导入示例模板（.json / .md）。 */
@Component
public class OjTemplateGenerator {

    public record TemplateFile(String fileName, String contentType, byte[] bytes) {
    }

    private static final String JSON_TEMPLATE = """
            {
              "problems": [
                {
                  "title": "两数之和（标准输入版）",
                  "difficulty": 1,
                  "timeLimitMs": 2000,
                  "memoryLimitMb": 256,
                  "description": "给定一个整数数组长度 n、目标值 target，以及 n 个整数，请你找出数组中相加等于 target 的两个不同下标（0-based），按升序输出这两个下标（空格分隔）。题目保证恰好存在唯一解。\\n\\n### 输入格式\\n第一行包含两个整数 n 和 target（2 <= n <= 10^5）。\\n第二行包含 n 个空格分隔的整数。\\n\\n### 输出格式\\n输出两个空格分隔的整数，表示满足条件的下标。",
                  "templateCode": "import sys\\n\\ndef solve() -> None:\\n    data = list(map(int, sys.stdin.read().split()))\\n    if not data:\\n        return\\n    n, target = data[0], data[1]\\n    nums = data[2:2 + n]\\n    # TODO: 输出满足条件的两个下标\\n\\nif __name__ == \\"__main__\\":\\n    solve()\\n",
                  "testcases": [
                    { "inputData": "4 9\\n2 7 11 15\\n", "expectedOutput": "0 1\\n", "sample": true },
                    { "inputData": "3 6\\n3 2 4\\n", "expectedOutput": "1 2\\n", "sample": true },
                    { "inputData": "2 6\\n3 3\\n", "expectedOutput": "0 1\\n", "sample": false },
                    { "inputData": "5 -1\\n-3 4 3 90 2\\n", "expectedOutput": "0 4\\n", "sample": false }
                  ]
                },
                {
                  "title": "区间最大连续子数组和",
                  "difficulty": 2,
                  "timeLimitMs": 2000,
                  "memoryLimitMb": 256,
                  "description": "给你一个长度为 n 的整数数组 nums，请你找出一个具有最大和的连续子数组（子数组最少包含一个元素），输出其最大和。\\n\\n### 输入格式\\n第一行一个整数 n（1 <= n <= 10^5）。\\n第二行 n 个空格分隔的整数。\\n\\n### 输出格式\\n一个整数，表示最大连续子数组和。",
                  "testcases": [
                    { "inputData": "9\\n-2 1 -3 4 -1 2 1 -5 4\\n", "expectedOutput": "6\\n", "sample": true },
                    { "inputData": "1\\n-5\\n", "expectedOutput": "-5\\n", "sample": false },
                    { "inputData": "5\\n5 4 -1 7 8\\n", "expectedOutput": "23\\n", "sample": false }
                  ]
                }
              ]
            }
            """;

    private static final String MD_TEMPLATE = """
            ## 题目：两数之和（标准输入版）
            难度：简单
            时间限制：2000ms
            内存限制：256MB

            ### 题目描述
            给定整数数组长度 `n`、目标值 `target` 以及 `n` 个整数，请找出两个不同下标（从 0 开始）使得两数之和等于 `target`，按升序输出这两个下标。题目保证恰好存在唯一解。

            ### 输入格式
            第一行两个整数 `n` 和 `target`（`2 <= n <= 10^5`）。
            第二行 `n` 个空格分隔的整数。

            ### 输出格式
            两个空格分隔的整数，表示答案下标。

            ### 初始模板
            ```python
            import sys

            def solve() -> None:
                data = list(map(int, sys.stdin.read().split()))
                if not data:
                    return
                n, target = data[0], data[1]
                nums = data[2:2 + n]
                # TODO: 输出答案下标

            if __name__ == "__main__":
                solve()
            ```

            ### 示例用例
            输入：
            ```text
            4 9
            2 7 11 15
            ```
            输出：
            ```text
            0 1
            ```

            输入：
            ```text
            3 6
            3 2 4
            ```
            输出：
            ```text
            1 2
            ```

            ### 隐藏用例
            输入：
            ```text
            2 6
            3 3
            ```
            输出：
            ```text
            0 1
            ```

            输入：
            ```text
            5 -1
            -3 4 3 90 2
            ```
            输出：
            ```text
            0 4
            ```

            ---

            ## 题目：区间最大连续子数组和
            难度：中等
            时间限制：2000ms
            内存限制：256MB

            ### 题目描述
            给定长度为 `n` 的整数数组，请找出一个至少包含一个元素的连续子数组，使其元素之和最大，并输出该最大和。

            ### 示例用例
            输入：
            ```text
            9
            -2 1 -3 4 -1 2 1 -5 4
            ```
            输出：
            ```text
            6
            ```

            ### 隐藏用例
            输入：
            ```text
            1
            -5
            ```
            输出：
            ```text
            -5
            ```

            输入：
            ```text
            5
            5 4 -1 7 8
            ```
            输出：
            ```text
            23
            ```
            """;

    public TemplateFile generate(String formatRaw) {
        String fmt = formatRaw == null ? "json" : formatRaw.trim().toLowerCase(Locale.ROOT);
        return switch (fmt) {
            case "json" -> new TemplateFile(
                    "oj-problem-import-template.json",
                    "application/json; charset=utf-8",
                    JSON_TEMPLATE.getBytes(StandardCharsets.UTF_8));
            case "md", "markdown" -> new TemplateFile(
                    "oj-problem-import-template.md",
                    "text/markdown; charset=utf-8",
                    MD_TEMPLATE.getBytes(StandardCharsets.UTF_8));
            default -> throw new PracticeException(
                    PracticeErrorCode.BAD_REQUEST, "仅支持 json / md 两种编程题模板格式");
        };
    }
}
