package org.leon.aimodule.questionimport;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.leon.aimodule.chat.service.ModelParams;
import org.leon.aimodule.chat.service.ModelResolver;
import org.leon.aimodule.chat.stream.ChatModelGateway;
import org.leon.aimodule.tool.PersonalQuestionBankSaveTool;
import org.springframework.ai.model.function.FunctionCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Flux;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiQuestionImportTest {

    @Test
    void textExtractorSupportsMarkdownDocxAndPdf() throws Exception {
        ImportFileTextExtractor extractor = new ImportFileTextExtractor();

        ImportFileTextExtractor.ExtractedText md = extractor.extract(
                "# 计算机网络\nTCP 三次握手".getBytes(StandardCharsets.UTF_8), "notes.md");
        assertEquals("md", md.fileType());
        assertTrue(md.text().contains("TCP 三次握手"));

        byte[] docxBytes;
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("操作系统进程调度笔记");
            doc.write(out);
            docxBytes = out.toByteArray();
        }
        ImportFileTextExtractor.ExtractedText docx = extractor.extract(docxBytes, "os.docx");
        assertEquals("docx", docx.fileType());
        assertTrue(docx.text().contains("操作系统进程调度笔记"));

        byte[] pdfBytes;
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            pdf.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("HTTP default port is 80");
                cs.endText();
            }
            pdf.save(out);
            pdfBytes = out.toByteArray();
        }
        ImportFileTextExtractor.ExtractedText parsedPdf = extractor.extract(pdfBytes, "http.pdf");
        assertEquals("pdf", parsedPdf.fileType());
        assertTrue(parsedPdf.text().contains("HTTP default port is 80"));

        assertThrows(QuestionImportException.class,
                () -> extractor.extract("abc".getBytes(StandardCharsets.UTF_8), "bad.exe"));
    }

    @Test
    void parserStripsThinkAndNormalizesAllFiveQuestionTypes() {
        AiQuestionExtractionParser parser = new AiQuestionExtractionParser();
        String raw = """
                <think>先分析材料中的知识点</think>
                ```json
                {
                  "suggestedSubjectName": "网络基础精练",
                  "questions": [
                    {
                      "type": 1,
                      "title": "HTTP 默认端口是多少？",
                      "options": ["A. 80", "B. 443"],
                      "answer": "a",
                      "analysis": "HTTP 明文端口 80",
                      "difficulty": 1,
                      "tags": ["HTTP", "HTTP"]
                    },
                    {
                      "type": "多选",
                      "title": "以下属于传输层协议的有？",
                      "options": [
                        {"optionKey": "A", "content": "TCP"},
                        {"optionKey": "B", "content": "UDP"},
                        {"optionKey": "C", "content": "IP"}
                      ],
                      "answer": ["B", "A"],
                      "analysis": "TCP 和 UDP 位于传输层",
                      "difficulty": 2,
                      "tags": ["传输层"]
                    },
                    {
                      "type": 3,
                      "title": "UDP 是面向连接的协议。",
                      "answer": "错误",
                      "analysis": "UDP 是无连接协议。",
                      "difficulty": 1
                    },
                    {
                      "type": 4,
                      "title": "TCP 通过 ____ 次握手建立连接。",
                      "answer": ["三"],
                      "analysis": "三次握手确认双方收发能力。"
                    },
                    {
                      "type": 5,
                      "title": "简述 TCP 与 UDP 的核心区别。",
                      "answer": "TCP 面向连接且可靠，UDP 无连接且低开销。",
                      "difficulty": 3
                    },
                    {
                      "type": 1,
                      "title": "坏题：缺少选项",
                      "options": [],
                      "answer": "A"
                    }
                  ]
                }
                ```
                """;

        AiQuestionExtractionParser.ParseOutcome outcome = parser.parse(raw, "fallback");
        assertEquals("网络基础精练", outcome.suggestedSubjectName());
        assertEquals(5, outcome.questions().size());
        assertEquals(1, outcome.warnings().size());

        assertEquals("\"A\"", outcome.questions().get(0).getAnswerJson());
        assertEquals("80", outcome.questions().get(0).getOptions().get(0).getContent());
        assertEquals(List.of("HTTP"), outcome.questions().get(0).getTags());
        assertEquals("[\"A\",\"B\"]", outcome.questions().get(1).getAnswerJson());
        assertEquals("false", outcome.questions().get(2).getAnswerJson());
        assertEquals("[\"三\"]", outcome.questions().get(3).getAnswerJson());
        assertEquals("\"TCP 面向连接且可靠，UDP 无连接且低开销。\"", outcome.questions().get(4).getAnswerJson());
    }

    @Test
    void mcpBridgeInvokesPrefixedToolAndUnwrapsTextContentEnvelope() {
        FunctionCallback mockTool = mock(FunctionCallback.class);
        when(mockTool.getName()).thenReturn("aimodule_practice_server_importPersonalQuestions");
        when(mockTool.call(anyString())).thenReturn("""
                [{"type":"text","text":"{\\"ok\\":true,\\"result\\":{\\"batchId\\":9,\\"subjectId\\":12,\\"subjectName\\":\\"AI计网\\",\\"totalRequested\\":1,\\"savedCount\\":1,\\"failedCount\\":0,\\"questionIds\\":[501],\\"errors\\":[]}}"}]
                """);

        ToolCallbackProvider provider = ToolCallbackProvider.from(mockTool);
        @SuppressWarnings("unchecked")
        ObjectProvider<ToolCallbackProvider> op = mock(ObjectProvider.class);
        when(op.orderedStream()).thenAnswer(inv -> Stream.of(provider));

        PracticeMcpBridge bridge = new PracticeMcpBridge(op, "http://127.0.0.1:19999", "tok");
        QuestionImportDtos.CommitRequest req = new QuestionImportDtos.CommitRequest();
        req.setNewSubjectName("AI计网");
        req.setSourceFileName("net.md");
        req.setQuestions(List.of(new QuestionImportDtos.ExtractedQuestion(
                3, "UDP 无连接", List.of(), "true", "解析", 1, List.of("UDP"))));

        QuestionImportDtos.CommitResponse resp = bridge.importPersonalQuestions("alice", req);
        assertEquals("mcp", resp.getVia());
        assertEquals("aimodule_practice_server_importPersonalQuestions", resp.getMcpToolName());
        assertEquals(12L, resp.getSubjectId());
        assertEquals(1, resp.getSavedCount());
        assertEquals(List.of(501L), resp.getQuestionIds());
    }

    @Test
    void unwrapMcpPayloadHandlesDirectAndDoubleEncodedJson() {
        JsonNode direct = PracticeMcpBridge.unwrapMcpPayload("{\"ok\":true}");
        assertTrue(direct.get("ok").asBoolean());

        JsonNode doubleEncoded = PracticeMcpBridge.unwrapMcpPayload("\"{\\\"ok\\\":false,\\\"error\\\":\\\"bad\\\"}\"");
        assertFalse(doubleEncoded.get("ok").asBoolean());
        assertEquals("bad", doubleEncoded.get("error").asText());
    }

    @Test
    void serviceExtractOrchestratesExtractorModelAndParser() {
        ModelResolver resolver = mock(ModelResolver.class);
        when(resolver.resolve("alice", "deepseek-chat", null, false))
                .thenReturn(new ModelResolver.Resolved(
                        new ModelParams("deepseek-chat", 0.7, 2048, false), null));

        ChatModelGateway gateway = mock(ChatModelGateway.class);
        when(gateway.stream(anyList(), any(), anyString(), any(), any()))
                .thenReturn(Flux.just(
                        new ChatModelGateway.ChatChunk("{\"suggestedSubjectName\":\"高数复习\",", null, null, null, null, null),
                        new ChatModelGateway.ChatChunk("\"questions\":[{\"type\":3,\"title\":\"可导必连续\",\"answer\":true,\"analysis\":\"基本定理\"}]}", null, "stop", null, null, null)
                ));

        AiQuestionImportService service = new AiQuestionImportService(
                new ImportFileTextExtractor(),
                new AiQuestionExtractionParser(),
                resolver,
                gateway,
                mock(PracticeMcpBridge.class));

        QuestionImportDtos.ExtractResponse resp = service.extractFromFile(
                "alice",
                "高等数学：函数在一点可导必连续。".getBytes(StandardCharsets.UTF_8),
                "math.md",
                "deepseek-chat",
                10,
                "偏重概念判断");

        assertEquals("math.md", resp.getFileName());
        assertEquals("高数复习", resp.getSuggestedSubjectName());
        assertEquals(1, resp.getQuestions().size());
        assertEquals("true", resp.getQuestions().get(0).getAnswerJson());
    }

    @Test
    void personalQuestionBankSaveChatToolNormalizesAndCallsMcpBridge() {
        PracticeMcpBridge bridge = mock(PracticeMcpBridge.class);
        QuestionImportDtos.CommitResponse saved = new QuestionImportDtos.CommitResponse();
        saved.setVia("mcp");
        saved.setMcpToolName("importPersonalQuestions");
        saved.setSubjectId(33L);
        saved.setSubjectName("数据库期末复习");
        saved.setSavedCount(1);
        saved.setFailedCount(0);
        when(bridge.importPersonalQuestions(anyString(), any())).thenReturn(saved);

        PersonalQuestionBankSaveTool tool =
                new PersonalQuestionBankSaveTool(new AiQuestionExtractionParser(), bridge);
        String out = tool.execute("""
                {
                  "newSubjectName": "数据库期末复习",
                  "sourceFileName": "期末复习重点.docx",
                  "questions": [
                    {
                      "type": 3,
                      "title": "关系数据库中主键不允许为 NULL。",
                      "answer": true,
                      "analysis": "实体完整性要求主键非空且唯一。"
                    }
                  ]
                }
                """, "admin");
        assertTrue(out.contains("\"ok\":true"));
        assertTrue(out.contains("\"via\":\"mcp\""));
        assertTrue(out.contains("数据库期末复习"));
    }

    @Test
    void parserPreservesCodeBlocksAndImageUrlsAndRejectsBase64() {
        AiQuestionExtractionParser parser = new AiQuestionExtractionParser();
        String raw = """
                {
                  "suggestedSubjectName": "算法图解",
                  "questions": [
                    {
                      "type": 3,
                      "title": "观察图示与代码：\\n![图](https://cdn.example.com/bst.png)\\n```python\\ndef f(x):\\n    return x + 1\\n```",
                      "answer": true,
                      "analysis": "外链图片地址和代码块应完整保留"
                    },
                    {
                      "type": 3,
                      "title": "非法内嵌图 ![x](data:image/jpeg;base64,/9j/4AAQ)",
                      "answer": true
                    }
                  ]
                }
                """;
        AiQuestionExtractionParser.ParseOutcome outcome = parser.parse(raw, "fallback");
        assertEquals(1, outcome.questions().size());
        assertTrue(outcome.questions().get(0).getTitle().contains("https://cdn.example.com/bst.png"));
        assertTrue(outcome.questions().get(0).getTitle().contains("```python"));
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).contains("Base64"));

        // 外层被 ```json 围栏包裹、同时题干内部又含 ```java 代码块时，也必须完整解析不截断
        String wrapped = "```json\n" + raw + "\n```";
        AiQuestionExtractionParser.ParseOutcome wrappedOutcome = parser.parse(wrapped, "fallback");
        assertEquals(1, wrappedOutcome.questions().size());
        assertTrue(wrappedOutcome.questions().get(0).getTitle().contains("```python"));
    }
}
