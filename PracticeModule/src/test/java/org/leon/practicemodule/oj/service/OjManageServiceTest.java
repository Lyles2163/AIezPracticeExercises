package org.leon.practicemodule.oj.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.oj.mapper.OjProblemMapper;
import org.leon.practicemodule.oj.mapper.OjTestcaseMapper;
import org.leon.practicemodule.oj.parse.OjDocumentParser;
import org.leon.practicemodule.oj.parse.OjProblemValidator;
import org.leon.practicemodule.oj.parse.OjTemplateGenerator;
import org.leon.practicemodule.oj.pojo.OjManageRequests;
import org.leon.practicemodule.oj.pojo.OjProblem;
import org.leon.practicemodule.oj.pojo.OjTestcase;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.ShareConstants;
import org.leon.practicemodule.share.service.ShareReviewService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OjManageServiceTest {

    private final OjProblemMapper problemMapper = mock(OjProblemMapper.class);
    private final OjTestcaseMapper testcaseMapper = mock(OjTestcaseMapper.class);
    private final ResourceShareMapper shareMapper = mock(ResourceShareMapper.class);
    private final ShareReviewService shareReviewService = mock(ShareReviewService.class);
    private final OjProblemValidator validator = new OjProblemValidator();
    private final OjDocumentParser documentParser = new OjDocumentParser();
    private final OjTemplateGenerator templateGenerator = new OjTemplateGenerator();

    private final OjManageService service = new OjManageService(
            problemMapper, testcaseMapper, shareMapper, shareReviewService,
            validator, documentParser, templateGenerator);

    @Test
    @DisplayName("新建编程题：写入 oj_problem、oj_testcase 并初始化 PRIVATE 共享行")
    void createProblemInitializesPrivateShare() {
        when(problemMapper.insert(org.mockito.ArgumentMatchers.<OjProblem>any())).thenAnswer(inv -> {
            inv.getArgument(0, OjProblem.class).setId(101L);
            return 1;
        });
        QbResourceShare share = new QbResourceShare();
        share.setOwnerId(8L);
        share.setShareStatus(ShareConstants.STATUS_PRIVATE);
        when(shareReviewService.initPrivateShare(ShareConstants.TYPE_OJ_PROBLEM, 101L, 8L)).thenReturn(share);

        var detail = service.createProblem(8L, sampleReq("回文判断"));

        assertEquals(101L, detail.getId());
        assertEquals(ShareConstants.STATUS_PRIVATE, detail.getShareStatus());
        assertEquals(2, detail.getTestcases().size());
        verify(testcaseMapper, times(2)).insert(org.mockito.ArgumentMatchers.<OjTestcase>any());
        verify(shareReviewService).initPrivateShare(ShareConstants.TYPE_OJ_PROBLEM, 101L, 8L);
    }

    @Test
    @DisplayName("编辑已共享编程题：触发自动重置为 PRIVATE 并标记 shareReset=true")
    void updateApprovedProblemResetsShareStatus() {
        OjProblem existing = new OjProblem();
        existing.setId(55L);
        existing.setTitle("旧标题");
        when(problemMapper.selectById(55L)).thenReturn(existing);

        QbResourceShare owned = new QbResourceShare();
        owned.setOwnerId(8L);
        owned.setShareStatus(ShareConstants.STATUS_APPROVED);

        QbResourceShare afterReset = new QbResourceShare();
        afterReset.setOwnerId(8L);
        afterReset.setShareStatus(ShareConstants.STATUS_PRIVATE);

        when(shareMapper.selectByResource(ShareConstants.TYPE_OJ_PROBLEM, 55L))
                .thenReturn(owned)
                .thenReturn(afterReset);
        when(shareReviewService.resetToPrivateOnEdit(eq(ShareConstants.TYPE_OJ_PROBLEM), eq(55L), eq(8L), any()))
                .thenReturn(true);

        var detail = service.updateProblem(8L, 55L, sampleReq("新标题"));

        assertTrue(detail.isShareReset());
        assertEquals(ShareConstants.STATUS_PRIVATE, detail.getShareStatus());
        verify(testcaseMapper).deleteByProblemId(55L);
        verify(shareReviewService).resetToPrivateOnEdit(eq(ShareConstants.TYPE_OJ_PROBLEM), eq(55L), eq(8L), any());
    }

    @Test
    @DisplayName("编辑他人编程题被拦截 -> 403")
    void rejectsEditingForeignProblem() {
        OjProblem existing = new OjProblem();
        existing.setId(55L);
        when(problemMapper.selectById(55L)).thenReturn(existing);

        QbResourceShare ownedByOther = new QbResourceShare();
        ownedByOther.setOwnerId(99L);
        ownedByOther.setShareStatus(ShareConstants.STATUS_PRIVATE);
        when(shareMapper.selectByResource(ShareConstants.TYPE_OJ_PROBLEM, 55L)).thenReturn(ownedByOther);

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.updateProblem(8L, 55L, sampleReq("越权修改")));
        assertEquals(PracticeErrorCode.FORBIDDEN, ex.errorCode());
    }

    private static OjManageRequests.SaveOjProblemReq sampleReq(String title) {
        OjManageRequests.TestcaseInput c1 = new OjManageRequests.TestcaseInput();
        c1.setInputData("aba\n");
        c1.setExpectedOutput("YES\n");
        c1.setSample(true);

        OjManageRequests.TestcaseInput c2 = new OjManageRequests.TestcaseInput();
        c2.setInputData("abc\n");
        c2.setExpectedOutput("NO\n");
        c2.setSample(false);

        OjManageRequests.SaveOjProblemReq req = new OjManageRequests.SaveOjProblemReq();
        req.setTitle(title);
        req.setDescription("判断给定字符串是否为回文串。");
        req.setDifficulty(1);
        req.setTimeLimitMs(2000);
        req.setMemoryLimitMb(256);
        req.setStatus(1);
        req.setTestcases(List.of(c1, c2));
        return req;
    }
}
