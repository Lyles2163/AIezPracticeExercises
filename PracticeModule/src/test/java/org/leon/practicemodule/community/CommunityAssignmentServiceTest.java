package org.leon.practicemodule.community;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.mapper.CmAssignmentMapper;
import org.leon.practicemodule.community.mapper.CmAssignmentQuestionMapper;
import org.leon.practicemodule.community.mapper.CmAssignmentSubmissionMapper;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.mapper.CommunityUserReadMapper;
import org.leon.practicemodule.community.pojo.CmAssignment;
import org.leon.practicemodule.community.pojo.CmAssignmentQuestion;
import org.leon.practicemodule.community.pojo.CmAssignmentSubmission;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CmClassroom;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityAssignmentService;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.QbQuestionMapper;
import org.leon.practicemodule.mapper.QbQuestionOptionMapper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.QbUserAnswerRecordMapper;
import org.leon.practicemodule.pojo.QbQuestion;
import org.leon.practicemodule.pojo.QbQuestionOption;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.pojo.QbUserAnswerRecord;
import org.leon.practicemodule.service.AnswerGrader;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommunityAssignmentServiceTest {

    private CmAssignmentMapper assignmentMapper;
    private CmAssignmentQuestionMapper questionMapper;
    private CmAssignmentSubmissionMapper submissionMapper;
    private CmClassMemberMapper memberMapper;
    private CmClassroomMapper classroomMapper;
    private CommunityUserReadMapper userReadMapper;
    private QbSubjectMapper subjectMapper;
    private QbQuestionMapper qbQuestionMapper;
    private QbQuestionOptionMapper qbOptionMapper;
    private QbUserAnswerRecordMapper answerRecordMapper;
    private CommunityAssignmentService service;

    @BeforeEach
    void setUp() {
        assignmentMapper = mock(CmAssignmentMapper.class);
        questionMapper = mock(CmAssignmentQuestionMapper.class);
        submissionMapper = mock(CmAssignmentSubmissionMapper.class);
        memberMapper = mock(CmClassMemberMapper.class);
        classroomMapper = mock(CmClassroomMapper.class);
        userReadMapper = mock(CommunityUserReadMapper.class);
        subjectMapper = mock(QbSubjectMapper.class);
        qbQuestionMapper = mock(QbQuestionMapper.class);
        qbOptionMapper = mock(QbQuestionOptionMapper.class);
        answerRecordMapper = mock(QbUserAnswerRecordMapper.class);

        CommunityUserHelper userHelper = new CommunityUserHelper(userReadMapper, classroomMapper, memberMapper);
        service = new CommunityAssignmentService(
                assignmentMapper, questionMapper, submissionMapper, memberMapper,
                subjectMapper, qbQuestionMapper, qbOptionMapper, answerRecordMapper,
                new AnswerGrader(), userHelper);
    }

    private void stubClassroomAndRole(Long classId, Long userId, String role) {
        CmClassroom room = new CmClassroom();
        room.setId(classId);
        room.setStatus(1);
        when(classroomMapper.selectById(classId)).thenReturn(room);

        CmClassMember member = new CmClassMember();
        member.setClassId(classId);
        member.setUserId(userId);
        member.setRole(role);
        when(memberMapper.selectOne(classId, userId)).thenReturn(member);
    }

    @Test
    @DisplayName("老师混合题库选题与自编题发布班级练习，普通学生无权发布")
    void publishAssignment_teacherSucceeds_studentForbidden() {
        stubClassroomAndRole(1L, 10L, "TEACHER");
        stubClassroomAndRole(1L, 20L, "STUDENT");

        QbSubject subj = new QbSubject();
        subj.setId(5L);
        subj.setName("Java 基础");
        when(subjectMapper.selectVisibleEnabledSubjects(10L)).thenReturn(List.of(subj));
        when(subjectMapper.selectById(5L)).thenReturn(subj);

        QbQuestion bankQ = new QbQuestion();
        bankQ.setId(501L);
        bankQ.setSubjectId(5L);
        bankQ.setType(1);
        bankQ.setStatus(1);
        bankQ.setTitle("Java 中接口默认方法的关键字是？");
        bankQ.setAnswerJson("\"A\"");
        bankQ.setAnalysis("Java 8 引入 default 关键字");
        bankQ.setDifficulty(1);
        when(qbQuestionMapper.selectById(501L)).thenReturn(bankQ);

        QbQuestionOption optA = new QbQuestionOption();
        optA.setQuestionId(501L);
        optA.setOptionKey("A");
        optA.setContent("default");
        QbQuestionOption optB = new QbQuestionOption();
        optB.setQuestionId(501L);
        optB.setOptionKey("B");
        optB.setContent("virtual");
        when(qbOptionMapper.selectDisplayOptions(501L)).thenReturn(List.of(optA, optB));

        doAnswer(inv -> {
            CmAssignment a = inv.getArgument(0);
            a.setId(900L);
            return 1;
        }).when(assignmentMapper).insert(any(CmAssignment.class));
        when(memberMapper.countByClassIds(any())).thenReturn(List.of(new CmClassMemberMapper.ClassCountRow(1L, 12)));
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(10L, "t1", "USER", "王老师", null)
        ));

        CommunityRequests.CreateAssignmentReq req = new CommunityRequests.CreateAssignmentReq(
                "第1周随堂练", "覆盖集合与并发", 5L, null,
                List.of(501L),
                List.of(new CommunityRequests.CustomQuestionInput(
                        3, "HashMap 线程安全吗？", null, "false", "HashMap 非线程安全", 1, 10))
        );

        PracticeException forbidden = assertThrows(PracticeException.class,
                () -> service.publishAssignment(20L, 1L, req));
        assertEquals(PracticeErrorCode.FORBIDDEN, forbidden.errorCode());

        CommunityVOs.AssignmentSummaryVO vo = service.publishAssignment(10L, 1L, req);
        assertEquals(900L, vo.id());
        assertEquals(2, vo.questionCount());
        verify(questionMapper, times(2)).insert(any(CmAssignmentQuestion.class));
    }

    @Test
    @DisplayName("未交卷学生不可见标准答案与解析，交卷后自动判分且不重复统计刷题时长")
    void assignmentFlow_hidesAnswerBeforeSubmit_andGradesWithoutDoubleCounting() {
        stubClassroomAndRole(1L, 20L, "STUDENT");

        CmAssignment assign = new CmAssignment();
        assign.setId(900L);
        assign.setClassId(1L);
        assign.setTeacherId(10L);
        assign.setTitle("并发测验");
        assign.setStatus("PUBLISHED");
        assign.setQuestionCount(2);
        assign.setCreatedAt(new Date());
        when(assignmentMapper.selectById(900L)).thenReturn(assign);

        CmAssignmentQuestion qBank = new CmAssignmentQuestion();
        qBank.setId(1001L);
        qBank.setAssignmentId(900L);
        qBank.setSourceQuestionId(501L);
        qBank.setType(1);
        qBank.setTitle("题库题");
        qBank.setOptionsJson("[{\"optionKey\":\"A\",\"content\":\"正确\"},{\"optionKey\":\"B\",\"content\":\"错误\"}]");
        qBank.setAnswerJson("\"A\"");
        qBank.setAnalysis("选 A");
        qBank.setScore(10);
        qBank.setSortOrder(1);

        CmAssignmentQuestion qCustom = new CmAssignmentQuestion();
        qCustom.setId(1002L);
        qCustom.setAssignmentId(900L);
        qCustom.setSourceQuestionId(null);
        qCustom.setType(3);
        qCustom.setTitle("自定义判断题");
        qCustom.setAnswerJson("false");
        qCustom.setAnalysis("应为 false");
        qCustom.setScore(10);
        qCustom.setSortOrder(2);

        QbQuestion sourceQ = new QbQuestion();
        sourceQ.setId(501L);
        sourceQ.setSubjectId(5L);
        when(qbQuestionMapper.selectById(501L)).thenReturn(sourceQ);

        when(questionMapper.selectByAssignment(900L)).thenReturn(List.of(qBank, qCustom));
        when(submissionMapper.selectOne(900L, 20L)).thenReturn(null);
        when(memberMapper.countByClassIds(any())).thenReturn(List.of(new CmClassMemberMapper.ClassCountRow(1L, 5)));
        when(submissionMapper.countByAssignmentIds(any())).thenReturn(List.of());
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(10L, "t1", "USER", "王老师", null)
        ));

        // 未交卷：不泄题
        CommunityVOs.AssignmentDetailVO before = service.getAssignmentDetail(20L, 900L);
        assertFalse(before.canManage());
        assertEquals(2, before.questions().size());
        assertNull(before.questions().get(0).answerJson());
        assertNull(before.questions().get(0).analysis());

        // 交卷：1 题库题答对 + 1 自编题答错，总耗时 120s
        CommunityVOs.SubmitAssignmentVO res = service.submitAssignment(20L, 900L,
                new CommunityRequests.SubmitAssignmentReq(
                        List.of(
                                new CommunityRequests.AnswerEntryInput(1001L, "\"A\""),
                                new CommunityRequests.AnswerEntryInput(1002L, "true")
                        ),
                        120
                ));

        assertEquals(2, res.totalQuestions());
        assertEquals(1, res.correctCount());
        assertEquals(10, res.earnedScore());
        assertEquals(20, res.maxScore());
        assertEquals(0.5, res.accuracyRate());

        // 题库题同步到 qb_user_answer_record（60s），自编题仅计 60s 到 extraDurationSeconds，避免双算
        ArgumentCaptor<QbUserAnswerRecord> recCaptor = ArgumentCaptor.forClass(QbUserAnswerRecord.class);
        verify(answerRecordMapper, times(1)).insert(recCaptor.capture());
        assertEquals(501L, recCaptor.getValue().getQuestionId());
        assertEquals(60000, recCaptor.getValue().getDurationMs());

        ArgumentCaptor<CmAssignmentSubmission> subCaptor = ArgumentCaptor.forClass(CmAssignmentSubmission.class);
        verify(submissionMapper).insert(subCaptor.capture());
        assertEquals(120, subCaptor.getValue().getDurationSeconds());
        assertEquals(60, subCaptor.getValue().getExtraDurationSeconds());
    }

    @Test
    @DisplayName("已截止关闭的练习拒绝学生继续提交")
    void submitAssignment_closedThrowsConflict() {
        stubClassroomAndRole(1L, 20L, "STUDENT");
        CmAssignment assign = new CmAssignment();
        assign.setId(901L);
        assign.setClassId(1L);
        assign.setStatus("CLOSED");
        when(assignmentMapper.selectById(901L)).thenReturn(assign);

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.submitAssignment(20L, 901L, new CommunityRequests.SubmitAssignmentReq(List.of(), 30)));
        assertEquals(PracticeErrorCode.CONFLICT, ex.errorCode());
    }
}
