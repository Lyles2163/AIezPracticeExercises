package org.leon.aimodule.questionimport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.aimodule.chat.provider.ProviderRoute;
import org.leon.aimodule.chat.service.ModelParams;
import org.leon.aimodule.chat.service.ModelResolver;
import org.leon.aimodule.chat.stream.ChatModelGateway;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiOjImportServiceTest {

    private final ImportFileTextExtractor textExtractor = new ImportFileTextExtractor();
    private final AiOjExtractionParser parser = new AiOjExtractionParser();
    private final ModelResolver modelResolver = mock(ModelResolver.class);
    private final ChatModelGateway chatGateway = mock(ChatModelGateway.class);
    private final PracticeMcpBridge mcpBridge = mock(PracticeMcpBridge.class);

    private final AiOjImportService service = new AiOjImportService(
            textExtractor, parser, modelResolver, chatGateway, mcpBridge);

    @Test
    @DisplayName("剥离 <think> 与 Markdown 围栏并解析出结构化编程题与测试用例")
    void extractsAndSanitizesOjProblemsFromDocument() {
        ModelParams params = new ModelParams("gpt-4o-mini", 0.2, 4096, false);
        ProviderRoute route = mock(ProviderRoute.class);
        when(modelResolver.resolve("alice", null, null, false))
                .thenReturn(new ModelResolver.Resolved(params, route));

        String llmJson = """
                <think>先整理输入输出格式</think>
                ```json
                {
                  "problems": [
                    {
                      "title": "求区间和",
                      "description": "输入 n 和 n 个整数，输出总和。",
                      "templateCode": "import java.util.Scanner;\\npublic class Main {}",
                      "difficulty": "简单",
                      "timeLimitMs": 1500,
                      "memoryLimitMb": 128,
                      "testcases": [
                        { "inputData": "3\\n1 2 3\\n", "expectedOutput": "6\\n", "sample": true },
                        { "inputData": "2\\n-5 5\\n", "expectedOutput": "0\\n", "sample": false }
                      ]
                    }
                  ]
                }
                ```
                """;
        when(chatGateway.stream(any(), any(), any(), any(), any()))
                .thenReturn(Flux.just(new ChatModelGateway.ChatChunk(llmJson, null, null, null, null, null)));

        var resp = service.extractOjFromFile(
                "alice",
                "算法讲义：求数组前缀和与总和".getBytes(StandardCharsets.UTF_8),
                "algo.md",
                null,
                5,
                null);

        assertEquals(1, resp.getProblems().size());
        var p = resp.getProblems().get(0);
        assertEquals("求区间和", p.getTitle());
        assertEquals(1, p.getDifficulty());
        assertNull(p.getTemplateCode(), "Java 模板应被自动过滤");
        assertEquals(2, p.getTestcases().size());
        assertTrue(p.getTestcases().get(0).isSample());
        assertFalse(p.getTestcases().get(1).isSample());
    }

    @Test
    @DisplayName("commitOjProblems 转发到 PracticeMcpBridge")
    void commitsOjProblemsThroughBridge() {
        QuestionImportDtos.CommitOjRequest req = new QuestionImportDtos.CommitOjRequest();
        req.setSourceFileName("algo.md");
        req.setProblems(List.of(new QuestionImportDtos.ExtractedOjProblem(
                "A+B", "求两数之和", null, 1, 2000, 256,
                List.of(new QuestionImportDtos.ExtractedOjTestcase("1 2\n", "3\n", true))
        )));

        QuestionImportDtos.CommitOjResponse mockResp = new QuestionImportDtos.CommitOjResponse();
        mockResp.setVia("mcp");
        mockResp.setSavedCount(1);
        mockResp.setProblemIds(List.of(10L));
        when(mcpBridge.importPersonalOjProblems("alice", req)).thenReturn(mockResp);

        var got = service.commitOjProblems("alice", req);
        assertEquals("mcp", got.getVia());
        assertEquals(1, got.getSavedCount());
        verify(mcpBridge).importPersonalOjProblems("alice", req);
    }
}
