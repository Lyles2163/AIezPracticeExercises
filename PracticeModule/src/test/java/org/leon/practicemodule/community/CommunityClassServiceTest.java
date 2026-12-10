package org.leon.practicemodule.community;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.mapper.CmAssignmentMapper;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.mapper.CommunityUserReadMapper;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CmClassroom;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityClassService;
import org.leon.practicemodule.community.service.CommunityLeaderboardService;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommunityClassServiceTest {

    private CmClassroomMapper classroomMapper;
    private CmClassMemberMapper memberMapper;
    private CmAssignmentMapper assignmentMapper;
    private CommunityUserReadMapper userReadMapper;
    private CommunityLeaderboardService leaderboardService;
    private CommunityUserHelper userHelper;
    private CommunityClassService service;

    @BeforeEach
    void setUp() {
        classroomMapper = mock(CmClassroomMapper.class);
        memberMapper = mock(CmClassMemberMapper.class);
        assignmentMapper = mock(CmAssignmentMapper.class);
        userReadMapper = mock(CommunityUserReadMapper.class);
        leaderboardService = mock(CommunityLeaderboardService.class);
        userHelper = new CommunityUserHelper(userReadMapper, classroomMapper, memberMapper);
        service = new CommunityClassService(
                classroomMapper, memberMapper, assignmentMapper, userHelper, leaderboardService);
    }

    @Test
    @DisplayName("创建班级自动生成6位邀请码并将创建者设为老师")
    void createClass_enrollsCreatorAsTeacher() {
        when(classroomMapper.countByInviteCode(anyString())).thenReturn(0L);
        doAnswer(inv -> {
            CmClassroom c = inv.getArgument(0);
            c.setId(100L);
            return 1;
        }).when(classroomMapper).insert(any(CmClassroom.class));
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(10L, "prof_lin", "USER", "林老师", "/user/avatar/10.png")
        ));

        CommunityVOs.ClassCardVO card = service.createClass(10L, new CommunityRequests.CreateClassReq(
                "2026 高数冲刺班", "每周两次随堂测验", "amber", true));

        assertEquals(100L, card.id());
        assertEquals("2026 高数冲刺班", card.name());
        assertEquals("TEACHER", card.myRole());
        assertTrue(card.joined());
        assertNotNull(card.inviteCode());
        assertEquals(6, card.inviteCode().length());

        ArgumentCaptor<CmClassMember> memberCaptor = ArgumentCaptor.forClass(CmClassMember.class);
        verify(memberMapper).insert(memberCaptor.capture());
        assertEquals(100L, memberCaptor.getValue().getClassId());
        assertEquals(10L, memberCaptor.getValue().getUserId());
        assertEquals("TEACHER", memberCaptor.getValue().getRole());
    }

    @Test
    @DisplayName("邀请码入班自动成为学生并支持大小写归一")
    void joinClass_byInviteCodeEnrollsStudent() {
        CmClassroom room = new CmClassroom();
        room.setId(200L);
        room.setName("Java 架构实战班");
        room.setInviteCode("EZ8899");
        room.setTeacherId(10L);
        room.setIsPublic(1);
        room.setStatus(1);
        room.setCoverTone("indigo");

        when(classroomMapper.selectByInviteCode("EZ8899")).thenReturn(room);
        when(memberMapper.selectOne(200L, 20L)).thenReturn(null);
        when(memberMapper.countByClassIds(any())).thenReturn(List.of(new CmClassMemberMapper.ClassCountRow(200L, 2)));
        when(assignmentMapper.countByClassIds(any())).thenReturn(List.of());
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(10L, "teacher", "USER", "张老师", null)
        ));

        CommunityVOs.ClassCardVO card = service.joinClass(20L, new CommunityRequests.JoinClassReq(" ez8899 ", null));

        assertEquals(200L, card.id());
        assertEquals("STUDENT", card.myRole());
        assertTrue(card.joined());
        ArgumentCaptor<CmClassMember> joinCaptor = ArgumentCaptor.forClass(CmClassMember.class);
        verify(memberMapper).insert(joinCaptor.capture());
        assertEquals(200L, joinCaptor.getValue().getClassId());
        assertEquals(20L, joinCaptor.getValue().getUserId());
        assertEquals("STUDENT", joinCaptor.getValue().getRole());
    }

    @Test
    @DisplayName("班级唯一老师不能直接退班或被降级为学生")
    void soleTeacher_cannotLeaveOrBeDemoted() {
        CmClassroom room = new CmClassroom();
        room.setId(300L);
        room.setStatus(1);
        CmClassMember teacher = new CmClassMember();
        teacher.setClassId(300L);
        teacher.setUserId(10L);
        teacher.setRole("TEACHER");

        when(classroomMapper.selectById(300L)).thenReturn(room);
        when(memberMapper.selectOne(300L, 10L)).thenReturn(teacher);
        when(memberMapper.countTeachers(300L)).thenReturn(1);

        PracticeException leaveEx = assertThrows(PracticeException.class, () -> service.leaveClass(10L, 300L));
        assertEquals(PracticeErrorCode.CONFLICT, leaveEx.errorCode());

        PracticeException demoteEx = assertThrows(PracticeException.class,
                () -> service.updateMemberRole(10L, 300L, 10L, new CommunityRequests.UpdateMemberRoleReq("STUDENT")));
        assertEquals(PracticeErrorCode.CONFLICT, demoteEx.errorCode());
    }
}
