package org.leon.practicemodule.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.StatCountRow;
import org.leon.practicemodule.mapper.SubjectCleanupMapper;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.pojo.vo.SubjectDeleteVOs;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.ShareConstants;
import org.leon.practicemodule.share.service.ShareReviewService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("SubjectDeletionService：题库清理清单、权限校验与原子级联删除")
class SubjectDeletionServiceTest {

    private static final long ADMIN_ID = 1L;
    private static final long USER_A = 20L;
    private static final long USER_B = 30L;

    private QbSubjectMapper subjectMapper;
    private SubjectCleanupMapper cleanupMapper;
    private ResourceShareMapper shareMapper;
    private ShareReviewService shareReviewService;
    private CommunityUserHelper userHelper;
    private SubjectDeletionService service;

    @BeforeEach
    void setUp() {
        subjectMapper = mock(QbSubjectMapper.class);
        cleanupMapper = mock(SubjectCleanupMapper.class);
        shareMapper = mock(ResourceShareMapper.class);
        shareReviewService = mock(ShareReviewService.class);
        userHelper = mock(CommunityUserHelper.class);
        service = new SubjectDeletionService(
                subjectMapper, cleanupMapper, shareMapper, shareReviewService, userHelper);

        when(userHelper.isSystemAdmin(ADMIN_ID)).thenReturn(true);
        when(userHelper.isSystemAdmin(USER_A)).thenReturn(false);
        when(userHelper.isSystemAdmin(USER_B)).thenReturn(false);
    }

    private QbSubject subject(long id, String name, String key, long ownerId, int status) {
        QbSubject s = new QbSubject();
        s.setId(id);
        s.setName(name);
        s.setSubjectKey(key);
        s.setOwnerId(ownerId);
        s.setStatus(status);
        return s;
    }

    @Test
    @DisplayName("普通用户仅获取自己的个人题库清单（含停用）并带齐题数与套卷数")
    void normalUserListsOnlyPersonalSubjects() {
        QbSubject mine = subject(11L, "我的数据结构", "u20_ds", USER_A, 0);
        when(subjectMapper.selectPersonalSubjects(USER_A)).thenReturn(List.of(mine));
        when(subjectMapper.countAllQuestionRows(List.of(11L))).thenReturn(List.of(new StatCountRow(11L, 18)));
        when(subjectMapper.countEnabledQuestionRows(List.of(11L))).thenReturn(List.of(new StatCountRow(11L, 12)));
        when(subjectMapper.countAllPaperRows(List.of(11L))).thenReturn(List.of(new StatCountRow(11L, 2)));
        when(shareMapper.selectByResources(ShareConstants.TYPE_SUBJECT, List.of(11L))).thenReturn(List.of());
        when(userHelper.loadUserBriefs(anyCollection())).thenReturn(Map.of(
                USER_A, new CommunityVOs.UserBriefVO(USER_A, "alice", "爱丽丝", null, "USER")));

        List<SubjectDeleteVOs.ManageableSubjectVO> list = service.listManageableSubjects(USER_A);

        assertEquals(1, list.size());
        SubjectDeleteVOs.ManageableSubjectVO vo = list.get(0);
        assertEquals("PERSONAL", vo.getScope());
        assertEquals("爱丽丝", vo.getOwnerName());
        assertTrue(vo.isPersonal());
        assertTrue(vo.isCanDelete());
        assertEquals(0, vo.getStatus());
        assertEquals(18, vo.getQuestionCount());
        assertEquals(12, vo.getEnabledQuestionCount());
        assertEquals(2, vo.getPaperCount());
        verify(subjectMapper, never()).selectAllSubjectsForManage();
    }

    @Test
    @DisplayName("系统管理员获取全站全部题库，正确区分 PUBLIC / SHARED / PERSONAL")
    void adminListsAllSubjectsWithScopes() {
        QbSubject pub = subject(1L, "语文", "chinese", 1L, 1);
        QbSubject shared = subject(12L, "高数冲刺", "u30_math", USER_B, 1);
        QbSubject priv = subject(13L, "管理员自建", "u1_notes", ADMIN_ID, 1);

        QbResourceShare approved = new QbResourceShare();
        approved.setResourceType(ShareConstants.TYPE_SUBJECT);
        approved.setResourceId(12L);
        approved.setShareStatus(ShareConstants.STATUS_APPROVED);

        when(subjectMapper.selectAllSubjectsForManage()).thenReturn(List.of(pub, shared, priv));
        when(subjectMapper.countAllQuestionRows(List.of(1L, 12L, 13L))).thenReturn(List.of());
        when(subjectMapper.countEnabledQuestionRows(List.of(1L, 12L, 13L))).thenReturn(List.of());
        when(subjectMapper.countAllPaperRows(List.of(1L, 12L, 13L))).thenReturn(List.of());
        when(shareMapper.selectByResources(ShareConstants.TYPE_SUBJECT, List.of(1L, 12L, 13L)))
                .thenReturn(List.of(approved));
        when(userHelper.loadUserBriefs(anyCollection())).thenReturn(Map.of(
                USER_B, new CommunityVOs.UserBriefVO(USER_B, "bob", "鲍勃", null, "USER"),
                ADMIN_ID, new CommunityVOs.UserBriefVO(ADMIN_ID, "admin", "管理员", null, "ADMIN")));

        List<SubjectDeleteVOs.ManageableSubjectVO> list = service.listManageableSubjects(ADMIN_ID);

        assertEquals(3, list.size());
        assertEquals("PUBLIC", list.get(0).getScope());
        assertEquals("系统公共题库", list.get(0).getOwnerName());
        assertTrue(list.get(0).isCanDelete());

        assertEquals("SHARED", list.get(1).getScope());
        assertTrue(list.get(1).isShared());
        assertEquals("鲍勃", list.get(1).getOwnerName());

        assertEquals("PERSONAL", list.get(2).getScope());
        assertTrue(list.get(2).isPersonal());
    }

    @Test
    @DisplayName("作者级联删除个人题库时完整清理题目、套卷、批次与用户作答/错题/收藏/统计记录")
    void ownerCascadeDeletesAllRelatedRows() {
        QbSubject mine = subject(11L, "我的题库", "u20_bank", USER_A, 1);
        when(subjectMapper.selectById(11L)).thenReturn(mine);
        when(cleanupMapper.selectQuestionIdsBySubject(11L)).thenReturn(List.of(101L, 102L));
        when(cleanupMapper.countPapersBySubject(11L)).thenReturn(1L);
        when(cleanupMapper.selectBatchIdsBySubject(11L)).thenReturn(List.of(50L));
        when(cleanupMapper.deleteBatchesBySubject(11L)).thenReturn(1);
        when(cleanupMapper.deletePapersBySubject(11L)).thenReturn(1);
        when(cleanupMapper.deleteQuestionsByIds(List.of(101L, 102L))).thenReturn(2);
        when(cleanupMapper.deleteAnswerRecordsBySubject(11L)).thenReturn(9);
        when(cleanupMapper.deleteWrongsBySubject(11L)).thenReturn(3);
        when(cleanupMapper.deleteFavoritesBySubject(11L)).thenReturn(2);
        when(cleanupMapper.deleteExamAttemptsBySubject(11L)).thenReturn(1);

        SubjectDeleteVOs.SubjectDeleteResultVO res = service.deleteSubject(USER_A, 11L, true);

        assertEquals(11L, res.getSubjectId());
        assertEquals("我的题库", res.getSubjectName());
        assertEquals(2, res.getDeletedQuestions());
        assertEquals(1, res.getDeletedPapers());
        assertEquals(1, res.getDeletedBatches());
        assertEquals(9, res.getDeletedAnswerRecords());
        assertEquals(3, res.getDeletedWrongs());
        assertEquals(2, res.getDeletedFavorites());
        assertEquals(1, res.getDeletedAttempts());

        verify(cleanupMapper).deleteBatchItemsByBatchIds(List.of(50L));
        verify(cleanupMapper).deleteBatchItemsByQuestionIds(List.of(101L, 102L));
        verify(cleanupMapper).deleteOptionsByQuestionIds(List.of(101L, 102L));
        verify(cleanupMapper).deleteSubjectStatsBySubject(11L);
        verify(subjectMapper).deleteById(11L);
        verify(shareReviewService).cleanupDeletedResource(ShareConstants.TYPE_SUBJECT, 11L);
    }

    @Test
    @DisplayName("非空题库未传 cascade=true 时返回 40900 冲突保护")
    void nonEmptySubjectRequiresCascadeConfirmation() {
        QbSubject mine = subject(11L, "非空题库", "u20_bank", USER_A, 1);
        when(subjectMapper.selectById(11L)).thenReturn(mine);
        when(cleanupMapper.selectQuestionIdsBySubject(11L)).thenReturn(List.of(101L));
        when(cleanupMapper.countPapersBySubject(11L)).thenReturn(0L);

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.deleteSubject(USER_A, 11L, false));
        assertEquals(PracticeErrorCode.CONFLICT, ex.errorCode());
        verify(subjectMapper, never()).deleteById(any());
    }

    @Test
    @DisplayName("普通用户试图删除内置公共题库或他人题库一律返回 40300")
    void normalUserCannotDeletePublicOrForeignSubject() {
        QbSubject pub = subject(1L, "语文", "chinese", 1L, 1);
        QbSubject other = subject(22L, "别人的题库", "u30_bank", USER_B, 1);
        when(subjectMapper.selectById(1L)).thenReturn(pub);
        when(subjectMapper.selectById(22L)).thenReturn(other);

        assertEquals(PracticeErrorCode.FORBIDDEN, assertThrows(PracticeException.class,
                () -> service.deleteSubject(USER_A, 1L, true)).errorCode());
        assertEquals(PracticeErrorCode.FORBIDDEN, assertThrows(PracticeException.class,
                () -> service.deleteSubject(USER_A, 22L, true)).errorCode());
        verify(subjectMapper, never()).deleteById(any());
    }

    @Test
    @DisplayName("系统管理员可以级联删除内置公共题库与任意他人题库")
    void adminCanDeletePublicAndForeignSubjects() {
        QbSubject pub = subject(1L, "语文", "chinese", 1L, 1);
        when(subjectMapper.selectById(1L)).thenReturn(pub);
        when(cleanupMapper.selectQuestionIdsBySubject(1L)).thenReturn(List.of(1L, 2L, 3L));
        when(cleanupMapper.countPapersBySubject(1L)).thenReturn(0L);
        when(cleanupMapper.selectBatchIdsBySubject(1L)).thenReturn(List.of());
        when(cleanupMapper.deleteQuestionsByIds(List.of(1L, 2L, 3L))).thenReturn(3);

        SubjectDeleteVOs.SubjectDeleteResultVO res = service.deleteSubject(ADMIN_ID, 1L, true);

        assertEquals(1L, res.getSubjectId());
        assertEquals(3, res.getDeletedQuestions());
        verify(subjectMapper).deleteById(1L);
    }

    @Test
    @DisplayName("批量删除含无权项时先全量拦截，绝不出现半删")
    void batchDeleteChecksAllPermissionsBeforeDeletingAny() {
        QbSubject mine = subject(11L, "我的题库", "u20_bank", USER_A, 1);
        QbSubject pub = subject(1L, "语文", "chinese", 1L, 1);
        when(subjectMapper.selectById(11L)).thenReturn(mine);
        when(subjectMapper.selectById(1L)).thenReturn(pub);

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.batchDeleteSubjects(USER_A, List.of(11L, 1L), true));

        assertEquals(PracticeErrorCode.FORBIDDEN, ex.errorCode());
        verify(subjectMapper, never()).deleteById(any());
    }

    @Test
    @DisplayName("批量删除全部合法且自动去重，返回汇总统计")
    void batchDeleteDeduplicatesAndAggregates() {
        QbSubject s1 = subject(11L, "题库A", "u20_a", USER_A, 1);
        QbSubject s2 = subject(12L, "题库B", "u20_b", USER_A, 1);
        when(subjectMapper.selectById(11L)).thenReturn(s1);
        when(subjectMapper.selectById(12L)).thenReturn(s2);
        when(cleanupMapper.selectQuestionIdsBySubject(11L)).thenReturn(List.of(101L));
        when(cleanupMapper.selectQuestionIdsBySubject(12L)).thenReturn(List.of(201L, 202L));
        when(cleanupMapper.countPapersBySubject(11L)).thenReturn(1L);
        when(cleanupMapper.countPapersBySubject(12L)).thenReturn(0L);
        when(cleanupMapper.selectBatchIdsBySubject(any())).thenReturn(List.of());
        when(cleanupMapper.deletePapersBySubject(11L)).thenReturn(1);
        when(cleanupMapper.deleteQuestionsByIds(List.of(101L))).thenReturn(1);
        when(cleanupMapper.deleteQuestionsByIds(List.of(201L, 202L))).thenReturn(2);

        SubjectDeleteVOs.BatchDeleteSubjectsResultVO res =
                service.batchDeleteSubjects(USER_A, List.of(11L, 12L, 11L), true);

        assertEquals(2, res.getDeletedCount());
        assertEquals(List.of(11L, 12L), res.getDeletedSubjectIds());
        assertEquals(3, res.getDeletedQuestions());
        assertEquals(1, res.getDeletedPapers());
        verify(subjectMapper).deleteById(11L);
        verify(subjectMapper).deleteById(12L);
    }
}
