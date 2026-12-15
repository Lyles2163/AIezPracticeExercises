package org.leon.practicemodule.oj.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OjDocumentParserTest {

    private final OjDocumentParser parser = new OjDocumentParser();
    private final OjTemplateGenerator generator = new OjTemplateGenerator();
    private final OjProblemValidator validator = new OjProblemValidator();

    @Test
    @DisplayName("标准 JSON 模板可完整解析并通过校验")
    void parsesJsonTemplateCleanly() {
        OjTemplateGenerator.TemplateFile tpl = generator.generate("json");
        OjDocumentParser.ParsedOjBatch batch = parser.parse(tpl.bytes(), tpl.fileName());

        assertEquals("json", batch.fileType());
        assertEquals(2, batch.problems().size());
        assertTrue(batch.warnings().isEmpty());

        var first = validator.validateAndNormalize(batch.problems().get(0));
        assertEquals("两数之和（标准输入版）", first.title());
        assertEquals(4, first.testcases().size());
        assertTrue(first.testcases().get(0).sample());
        assertFalse(first.testcases().get(2).sample());
    }

    @Test
    @DisplayName("标准 Markdown 模板可完整解析多题与成对代码块测试用例")
    void parsesMarkdownTemplateCleanly() {
        OjTemplateGenerator.TemplateFile tpl = generator.generate("md");
        OjDocumentParser.ParsedOjBatch batch = parser.parse(tpl.bytes(), tpl.fileName());

        assertEquals("md", batch.fileType());
        assertEquals(2, batch.problems().size());
        assertTrue(batch.warnings().isEmpty());

        var first = validator.validateAndNormalize(batch.problems().get(0));
        assertEquals("两数之和（标准输入版）", first.title());
        assertEquals(1, first.difficulty());
        assertEquals(2000, first.timeLimitMs());
        assertEquals(256, first.memoryLimitMb());
        assertNotNull(first.templateCode());
        assertEquals(4, first.testcases().size());
        assertEquals("4 9\n2 7 11 15\n", first.testcases().get(0).inputData());
        assertEquals("0 1\n", first.testcases().get(0).expectedOutput());
        assertTrue(first.testcases().get(0).sample());
        assertFalse(first.testcases().get(3).sample());

        var second = validator.validateAndNormalize(batch.problems().get(1));
        assertEquals(2, second.difficulty());
        assertEquals(3, second.testcases().size());
    }

    @Test
    @DisplayName("不支持的文件扩展名返回 400")
    void rejectsUnsupportedExtension() {
        PracticeException ex = assertThrows(PracticeException.class,
                () -> parser.parse("hello".getBytes(StandardCharsets.UTF_8), "demo.pdf"));
        assertEquals(PracticeErrorCode.BAD_REQUEST, ex.errorCode());
    }

    @Test
    @DisplayName("未标记 sample 时校验器自动将第一条用例设为示例用例")
    void promotesFirstCaseToSampleIfNoneMarked() {
        String json = """
                {
                  "title": "A+B",
                  "description": "求和",
                  "testcases": [
                    { "inputData": "1 2\\n", "expectedOutput": "3\\n", "sample": false },
                    { "inputData": "3 4\\n", "expectedOutput": "7\\n", "sample": false }
                  ]
                }
                """;
        var batch = parser.parse(json.getBytes(StandardCharsets.UTF_8), "ab.json");
        var norm = validator.validateAndNormalize(batch.problems().get(0));
        assertTrue(norm.testcases().get(0).sample());
        assertFalse(norm.testcases().get(1).sample());
    }
}
