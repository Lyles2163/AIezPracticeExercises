package org.leon.practicemodule.community;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.mapper.CmStudySessionMapper;
import org.leon.practicemodule.community.mapper.CommunityLeaderboardMapper;
import org.leon.practicemodule.community.mapper.CommunityUserReadMapper;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CmClassroom;
import org.leon.practicemodule.community.pojo.CmStudySession;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityLeaderboardService;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommunityLeaderboardServiceTest {

    private CmClassMemberMapper memberMapper;
    private CmClassroomMapper classroomMapper;
    private CommunityUserReadMapper userReadMapper;
    private CommunityLeaderboardMapper leaderboardMapper;
    private CmStudySessionMapper studySessionMapper;
    private CommunityLeaderboardService service;

    @BeforeEach
    void setUp() {
        memberMapper = mock(CmClassMemberMapper.class);
        classroomMapper = mock(CmClassroomMapper.class);
        userReadMapper = mock(CommunityUserReadMapper.class);
        leaderboardMapper = mock(CommunityLeaderboardMapper.class);
        studySessionMapper = mock(CmStudySessionMapper.class);

        CommunityUserHelper userHelper = new CommunityUserHelper(userReadMapper, classroomMapper, memberMapper);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-09T08:00:00Z"), ZoneId.of("Asia/Shanghai"));
        service = new CommunityLeaderboardService(
                memberMapper, leaderboardMapper, studySessionMapper, userHelper, fixedClock);
    }

    @Test
    @DisplayName("刷题时长榜与学习时长榜按各自口径独立排序")
    void leaderboard_ranksDrillAndStudySeparately() {
        CmClassroom room = new CmClassroom();
        room.setId(1L);
        room.setStatus(1);
        when(classroomMapper.selectById(1L)).thenReturn(room);

        CmClassMember alice = new CmClassMember();
        alice.setClassId(1L);
        alice.setUserId(101L);
        alice.setRole("STUDENT");

        CmClassMember bob = new CmClassMember();
        bob.setClassId(1L);
        bob.setUserId(102L);
        bob.setRole("STUDENT");

        when(memberMapper.selectOne(1L, 101L)).thenReturn(alice);
        when(memberMapper.selectByClass(1L)).thenReturn(List.of(alice, bob));
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(101L, "alice", "USER", "爱丽丝", null),
                new CommunityUserReadMapper.UserBriefRow(102L, "bob", "USER", "鲍勃", null)
        ));

        // Alice 刷题 1800s，无额外学习打卡 => drill=1800, study=1800
        // Bob 刷题 600s + 专注学习打卡 3000s => drill=600, study=3600
        when(leaderboardMapper.aggregateAnswers(any(), any())).thenReturn(List.of(
                new CommunityLeaderboardMapper.AnswerAggRow(101L, 20, 18, 1_800_000L, 0),
                new CommunityLeaderboardMapper.AnswerAggRow(102L, 8, 7, 600_000L, 0)
        ));
        when(leaderboardMapper.aggregateOj(any(), any())).thenReturn(List.of());
        when(leaderboardMapper.aggregateClassAssignments(anyLong(), any(), any())).thenReturn(List.of());
        when(leaderboardMapper.aggregateStudySessions(any(), any())).thenReturn(List.of(
                new CommunityLeaderboardMapper.StudySessionAggRow(102L, 2, 3000L)
        ));

        CommunityVOs.LeaderboardVO drillBoard = service.getClassLeaderboard(101L, 1L, "drill", "week");
        assertEquals("drill", drillBoard.metric());
        assertEquals(1, drillBoard.myRank());
        assertEquals(101L, drillBoard.entries().get(0).userId());
        assertEquals(1800L, drillBoard.entries().get(0).drillDurationSeconds());
        assertEquals(102L, drillBoard.entries().get(1).userId());

        CommunityVOs.LeaderboardVO studyBoard = service.getClassLeaderboard(101L, 1L, "study", "week");
        assertEquals("study", studyBoard.metric());
        assertEquals(2, studyBoard.myRank());
        assertEquals(102L, studyBoard.entries().get(0).userId());
        assertEquals(3600L, studyBoard.entries().get(0).studyDurationSeconds());
        assertEquals(5400L, studyBoard.totalStudyDurationSeconds());
    }

    @Test
    @DisplayName("专注学习打卡校验非法时长并封顶单次4小时")
    void checkinStudy_validatesAndCapsDuration() {
        PracticeException bad = assertThrows(PracticeException.class,
                () -> service.checkinStudy(101L, new CommunityRequests.StudyCheckinReq(null, 0, "复习")));
        assertEquals(PracticeErrorCode.BAD_REQUEST, bad.errorCode());

        doAnswer(inv -> {
            CmStudySession s = inv.getArgument(0);
            s.setId(55L);
            return 1;
        }).when(studySessionMapper).insert(any(CmStudySession.class));

        CommunityVOs.StudyCheckinVO vo = service.checkinStudy(101L,
                new CommunityRequests.StudyCheckinReq(null, 99999, "操作系统复习"));
        assertEquals(55L, vo.id());
        assertEquals(14400, vo.durationSeconds());
        assertEquals("操作系统复习", vo.topic());
    }
}
