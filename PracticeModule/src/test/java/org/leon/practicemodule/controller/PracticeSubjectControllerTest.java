package org.leon.practicemodule.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.commonjwt.pojo.Result;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.pojo.BatchDeleteSubjectsReq;
import org.leon.practicemodule.pojo.vo.SubjectDeleteVOs;
import org.leon.practicemodule.pojo.vo.SubjectItemVO;
import org.leon.practicemodule.service.SubjectDeletionService;
import org.leon.practicemodule.service.SubjectService;
import org.leon.practicemodule.service.UserIdentityService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PracticeSubjectControllerTest {

    private final SubjectService subjectService = mock(SubjectService.class);
    private final SubjectDeletionService deletionService = mock(SubjectDeletionService.class);
    private final UserIdentityService identity = mock(UserIdentityService.class);
    private final PracticeSubjectController controller =
            new PracticeSubjectController(subjectService, deletionService, identity);

    @Test
    @DisplayName("返回 Result 包裹，code=1")
    void wrapsInResult() {
        when(identity.resolveUserId("admin")).thenReturn(1L);
        SubjectItemVO vo = new SubjectItemVO();
        vo.setId(1L);
        when(subjectService.listSubjects(1L)).thenReturn(List.of(vo));

        Result<List<SubjectItemVO>> r = controller.list("admin");

        assertEquals(1, r.getCode());
        assertEquals(1, r.getData().size());
        assertEquals(1L, r.getData().get(0).getId());
    }

    @Test
    @DisplayName("身份解析失败时异常向上抛给 advice，控制器不吞")
    void propagatesIdentityFailure() {
        when(identity.resolveUserId(eq("ghost")))
                .thenThrow(new PracticeException(PracticeErrorCode.IDENTITY_MISSING, "用户身份不存在，请重新登录"));

        PracticeException e = assertThrows(PracticeException.class, () -> controller.list("ghost"));
        assertEquals(PracticeErrorCode.IDENTITY_MISSING, e.errorCode());
        verify(subjectService, never()).listSubjects(anyLong());
    }

    @Test
    @DisplayName("GET /practice/subject/manage-list、DELETE /{id}、POST /batch-delete 转发身份与结果")
    void deletionEndpointsDelegateCleanly() {
        when(identity.resolveUserId("alice")).thenReturn(20L);
        SubjectDeleteVOs.ManageableSubjectVO item = new SubjectDeleteVOs.ManageableSubjectVO();
        item.setId(9L);
        item.setName("我的题库");
        when(deletionService.listManageableSubjects(20L)).thenReturn(List.of(item));

        Result<List<SubjectDeleteVOs.ManageableSubjectVO>> listRes = controller.listManageable("alice");
        assertEquals(1, listRes.getCode());
        assertEquals(1, listRes.getData().size());

        SubjectDeleteVOs.SubjectDeleteResultVO delVo =
                new SubjectDeleteVOs.SubjectDeleteResultVO(9L, "我的题库", 5, 1, 1, 2, 0, 0, 0);
        when(deletionService.deleteSubject(20L, 9L, true)).thenReturn(delVo);

        Result<SubjectDeleteVOs.SubjectDeleteResultVO> delRes = controller.delete("alice", 9L, true);
        assertEquals(1, delRes.getCode());
        assertEquals(5, delRes.getData().getDeletedQuestions());

        BatchDeleteSubjectsReq req = new BatchDeleteSubjectsReq();
        req.setSubjectIds(List.of(9L, 10L));
        req.setCascade(true);
        SubjectDeleteVOs.BatchDeleteSubjectsResultVO batchVo =
                new SubjectDeleteVOs.BatchDeleteSubjectsResultVO(2, List.of(9L, 10L), 12, 2);
        when(deletionService.batchDeleteSubjects(20L, List.of(9L, 10L), true)).thenReturn(batchVo);

        Result<SubjectDeleteVOs.BatchDeleteSubjectsResultVO> batchRes = controller.batchDelete("alice", req);
        assertEquals(1, batchRes.getCode());
        assertEquals(2, batchRes.getData().getDeletedCount());
    }
}
