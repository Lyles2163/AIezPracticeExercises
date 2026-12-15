package org.leon.practicemodule.share.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.QbQuestionMapper;
import org.leon.practicemodule.mapper.QbQuestionOptionMapper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.oj.mapper.OjProblemMapper;
import org.leon.practicemodule.oj.mapper.OjTestcaseMapper;
import org.leon.practicemodule.oj.pojo.OjProblem;
import org.leon.practicemodule.oj.pojo.OjTestcase;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.mapper.ShareReviewLogMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.QbShareReviewLog;
import org.leon.practicemodule.share.pojo.ShareConstants;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShareReviewServiceTest {

    private final ResourceShareMapper shareMapper = mock(ResourceShareMapper.class);
    private final ShareReviewLogMapper logMapper = mock(ShareReviewLogMapper.class);
    private final QbSubjectMapper subjectMapper = mock(QbSubjectMapper.class);
    private final QbQuestionMapper questionMapper = mock(QbQuestionMapper.class);
    private final QbQuestionOptionMapper optionMapper = mock(QbQuestionOptionMapper.class);
    private final OjProblemMapper ojProblemMapper = mock(OjProblemMapper.class);
    private final OjTestcaseMapper ojTestcaseMapper = mock(OjTestcaseMapper.class);
    private final CommunityUserHelper userHelper = mock(CommunityUserHelper.class);

    private final ShareReviewService service = new ShareReviewService(
            shareMapper, logMapper, subjectMapper, questionMapper,
            optionMapper, ojProblemMapper, ojTestcaseMapper, userHelper);

    @Test
    @DisplayName("非管理员访问审核中心接口被拒绝 -> 403")
    void rejectsNonAdminReviewActions() {
        when(userHelper.isSystemAdmin(7L)).thenReturn(false);

        PracticeException ex = assertThrows(PracticeException.class, () -> service.getAdminSummary(7L));
        assertEquals(PracticeErrorCode.FORBIDDEN, ex.errorCode());
    }

    @Test
    @DisplayName("个人科目无启用题目时不允许提交共享 -> 400")
    void rejectsEmptySubjectShareSubmit() {
        QbSubject subject = new QbSubject();
        subject.setId(20L);
        subject.setOwnerId(7L);
        subject.setStatus(1);
        when(subjectMapper.selectById(20L)).thenReturn(subject);
        when(questionMapper.selectCount(any())).thenReturn(0L);

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.submitShare(7L, ShareConstants.TYPE_SUBJECT, 20L, "请审核"));
        assertEquals(PracticeErrorCode.BAD_REQUEST, ex.errorCode());
    }

    @Test
    @DisplayName("编程题申请共享 -> 管理员审核通过 -> 强制下架完整状态机")
    void fullOjShareLifecycle() {
        OjProblem problem = new OjProblem();
        problem.setId(88L);
        problem.setTitle("两数之和");
        problem.setDescription("求两数之和");
        problem.setStatus(1);
        when(ojProblemMapper.selectById(88L)).thenReturn(problem);
        when(ojTestcaseMapper.selectByProblemId(88L)).thenReturn(List.of(new OjTestcase()));

        QbResourceShare row = new QbResourceShare();
        row.setId(1L);
        row.setResourceType(ShareConstants.TYPE_OJ_PROBLEM);
        row.setResourceId(88L);
        row.setOwnerId(7L);
        row.setShareStatus(ShareConstants.STATUS_PRIVATE);
        when(shareMapper.selectByResource(ShareConstants.TYPE_OJ_PROBLEM, 88L)).thenReturn(row);
        when(userHelper.isSystemAdmin(1L)).thenReturn(true);

        // 1. 提交共享
        var submitted = service.submitShare(7L, ShareConstants.TYPE_OJ_PROBLEM, 88L, "经典算法题");
        assertEquals(ShareConstants.STATUS_PENDING, submitted.shareStatus());

        // 2. 管理员通过
        var approved = service.approve(1L, ShareConstants.TYPE_OJ_PROBLEM, 88L, "用例齐全");
        assertEquals(ShareConstants.STATUS_APPROVED, approved.shareStatus());

        // 3. 管理员强制下架必须填理由
        PracticeException missingNote = assertThrows(PracticeException.class,
                () -> service.forceUnshare(1L, ShareConstants.TYPE_OJ_PROBLEM, 88L, "  "));
        assertEquals(PracticeErrorCode.BAD_REQUEST, missingNote.errorCode());

        var unshared = service.forceUnshare(1L, ShareConstants.TYPE_OJ_PROBLEM, 88L, "题面数据范围有歧义");
        assertEquals(ShareConstants.STATUS_REJECTED, unshared.shareStatus());
        assertEquals("题面数据范围有歧义", unshared.reviewNote());

        verify(logMapper, times(3)).insert(org.mockito.ArgumentMatchers.<QbShareReviewLog>any());
    }

    @Test
    @DisplayName("编辑已过审资源自动重置为 PRIVATE 并写入 AUTO_RESET_ON_EDIT 日志")
    void resetToPrivateOnEditWritesAuditLog() {
        QbResourceShare row = new QbResourceShare();
        row.setId(2L);
        row.setResourceType(ShareConstants.TYPE_SUBJECT);
        row.setResourceId(30L);
        row.setOwnerId(7L);
        row.setShareStatus(ShareConstants.STATUS_APPROVED);
        when(shareMapper.selectByResource(ShareConstants.TYPE_SUBJECT, 30L)).thenReturn(row);

        boolean reset = service.resetToPrivateOnEdit(ShareConstants.TYPE_SUBJECT, 30L, 7L, "编辑科目题目");
        assertTrue(reset);
        assertEquals(ShareConstants.STATUS_PRIVATE, row.getShareStatus());
        verify(logMapper).insert(org.mockito.ArgumentMatchers.<QbShareReviewLog>any());
    }
}
