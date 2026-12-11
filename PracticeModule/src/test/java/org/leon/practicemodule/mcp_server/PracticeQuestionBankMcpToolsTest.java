package org.leon.practicemodule.mcp_server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.config.InternalTokenFilter;
import org.leon.practicemodule.manage.pojo.ManageRequests;
import org.leon.practicemodule.manage.pojo.vo.ManageVOs;
import org.leon.practicemodule.manage.service.PracticeManageService;
import org.leon.practicemodule.service.UserIdentityService;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PracticeQuestionBankMcpToolsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void listPersonalSubjectsReturnsUserSubjectsJson() throws Exception {
        PracticeManageService manage = mock(PracticeManageService.class);
        UserIdentityService identity = mock(UserIdentityService.class);
        when(identity.resolveUserId("alice")).thenReturn(42L);

        ManageVOs.MySubjectVO s = new ManageVOs.MySubjectVO();
        s.setId(9L);
        s.setName("操作系统笔记");
        s.setQuestionCount(12);
        when(manage.listMySubjects(42L)).thenReturn(List.of(s));

        PracticeQuestionBankMcpTools tools = new PracticeQuestionBankMcpTools(manage, identity);
        JsonNode json = MAPPER.readTree(tools.listPersonalSubjects("alice"));

        assertTrue(json.get("ok").asBoolean());
        assertEquals(1, json.get("subjects").size());
        assertEquals("操作系统笔记", json.get("subjects").get(0).get("name").asText());
    }

    @Test
    void importPersonalQuestionsParsesJsonAndDelegatesToManageService() throws Exception {
        PracticeManageService manage = mock(PracticeManageService.class);
        UserIdentityService identity = mock(UserIdentityService.class);
        when(identity.resolveUserId("alice")).thenReturn(42L);

        ManageVOs.BatchAiImportResultVO res = new ManageVOs.BatchAiImportResultVO();
        res.setBatchId(77L);
        res.setSubjectId(18L);
        res.setSubjectName("计算机网络");
        res.setTotalRequested(1);
        res.setSavedCount(1);
        res.setFailedCount(0);
        res.setQuestionIds(List.of(1001L));
        res.setErrors(List.of());
        when(manage.batchCreateQuestions(eq(42L), any())).thenReturn(res);

        PracticeQuestionBankMcpTools tools = new PracticeQuestionBankMcpTools(manage, identity);
        String payload = """
                [
                  {
                    "type": 1,
                    "title": "TCP 建立连接需要几次握手？",
                    "options": [
                      {"optionKey": "A", "content": "2 次"},
                      {"optionKey": "B", "content": "3 次"}
                    ],
                    "answerJson": "\\"B\\"",
                    "analysis": "TCP 采用三次握手建立可靠连接。",
                    "difficulty": 1,
                    "tags": ["TCP", "网络"]
                  }
                ]
                """;
        JsonNode json = MAPPER.readTree(
                tools.importPersonalQuestions("alice", 0L, "计算机网络", "notes.md", payload, 0L));

        assertTrue(json.get("ok").asBoolean());
        assertEquals(18L, json.get("result").get("subjectId").asLong());
        assertEquals(1, json.get("result").get("savedCount").asInt());

        ArgumentCaptor<ManageRequests.BatchAiImportReq> captor =
                ArgumentCaptor.forClass(ManageRequests.BatchAiImportReq.class);
        verify(manage).batchCreateQuestions(eq(42L), captor.capture());
        assertNull(captor.getValue().getSubjectId());
        assertNull(captor.getValue().getBatchId());
        assertEquals("计算机网络", captor.getValue().getNewSubjectName());
        assertEquals("notes.md", captor.getValue().getSourceFileName());
        assertEquals(1, captor.getValue().getQuestions().size());
    }

    @Test
    void importPersonalQuestionsForwardsPositiveBatchId() throws Exception {
        PracticeManageService manage = mock(PracticeManageService.class);
        UserIdentityService identity = mock(UserIdentityService.class);
        when(identity.resolveUserId("alice")).thenReturn(42L);

        ManageVOs.BatchAiImportResultVO res = new ManageVOs.BatchAiImportResultVO();
        res.setBatchId(77L);
        res.setSubjectId(18L);
        res.setSubjectName("四六级词汇");
        res.setTotalRequested(1);
        res.setSavedCount(1);
        res.setFailedCount(0);
        res.setQuestionIds(List.of(2002L));
        res.setErrors(List.of());
        when(manage.batchCreateQuestions(eq(42L), any())).thenReturn(res);

        PracticeQuestionBankMcpTools tools = new PracticeQuestionBankMcpTools(manage, identity);
        String payload = "[{\"type\":3,\"title\":\"abandon 的意思是放弃吗？\",\"options\":[],\"answerJson\":\"true\",\"analysis\":\"正确\",\"difficulty\":1,\"tags\":[\"词汇\"]}]";
        JsonNode json = MAPPER.readTree(
                tools.importPersonalQuestions("alice", 18L, "", "vocab.docx", payload, 77L));

        assertTrue(json.get("ok").asBoolean());
        ArgumentCaptor<ManageRequests.BatchAiImportReq> captor =
                ArgumentCaptor.forClass(ManageRequests.BatchAiImportReq.class);
        verify(manage).batchCreateQuestions(eq(42L), captor.capture());
        assertEquals(18L, captor.getValue().getSubjectId());
        assertEquals(77L, captor.getValue().getBatchId());
    }

    @Test
    void importPersonalQuestionsReturnsErrorJsonOnBlankInput() throws Exception {
        PracticeQuestionBankMcpTools tools = new PracticeQuestionBankMcpTools(
                mock(PracticeManageService.class), mock(UserIdentityService.class));
        JsonNode json = MAPPER.readTree(
                tools.importPersonalQuestions("alice", 1L, "", "a.txt", "  ", null));
        assertFalse(json.get("ok").asBoolean());
        assertTrue(json.get("error").asText().contains("questionsJson"));
    }

    @Test
    void internalTokenFilterAllowsOnlyLoopbackMcpEndpoints() {
        MockHttpServletRequest sseLocal = new MockHttpServletRequest("GET", "/sse");
        sseLocal.setRemoteAddr("127.0.0.1");
        assertTrue(InternalTokenFilter.isLoopbackMcpEndpoint(sseLocal));

        MockHttpServletRequest msgIpv6 = new MockHttpServletRequest("POST", "/mcp/message");
        msgIpv6.setRemoteAddr("0:0:0:0:0:0:0:1");
        assertTrue(InternalTokenFilter.isLoopbackMcpEndpoint(msgIpv6));

        MockHttpServletRequest sseRemote = new MockHttpServletRequest("GET", "/sse");
        sseRemote.setRemoteAddr("10.0.0.8");
        assertFalse(InternalTokenFilter.isLoopbackMcpEndpoint(sseRemote));

        MockHttpServletRequest bizLocal = new MockHttpServletRequest("GET", "/practice/my/subjects");
        bizLocal.setRemoteAddr("127.0.0.1");
        assertFalse(InternalTokenFilter.isLoopbackMcpEndpoint(bizLocal));
    }
}
