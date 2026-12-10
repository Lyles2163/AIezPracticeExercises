package org.leon.practicemodule.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.mapper.CmStudySessionMapper;
import org.leon.practicemodule.community.pojo.CmStudySession;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.FocusStatsMapper;
import org.leon.practicemodule.pojo.vo.FocusStatsVOs;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FocusStatsServiceTest {

    private FocusStatsMapper focusStatsMapper;
    private CmStudySessionMapper studySessionMapper;
    private FocusStatsService service;

    @BeforeEach
    void setUp() {
        focusStatsMapper = mock(FocusStatsMapper.class);
        studySessionMapper = mock(CmStudySessionMapper.class);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-09T08:00:00Z"), ZoneId.of("Asia/Shanghai"));
        service = new FocusStatsService(focusStatsMapper, studySessionMapper, fixedClock);
    }

    @Test
    @DisplayName("合并自主专注、科目刷题与 OJ 编程时长并按占比倒序输出")
    void getDistribution_mergesAllSourcesAndComputesPercentages() {
        CmStudySession s1 = new CmStudySession();
        s1.setId(1L);
        s1.setUserId(10L);
        s1.setTopic("背政治");
        s1.setDurationSeconds(3600);
        s1.setCreatedAt(new Date());

        CmStudySession s2 = new CmStudySession();
        s2.setId(2L);
        s2.setUserId(10L);
        s2.setTopic("背政治");
        s2.setDurationSeconds(1800);
        s2.setCreatedAt(new Date());

        when(focusStatsMapper.selectStudySessions(eq(10L), any(), any())).thenReturn(List.of(s1, s2));
        when(focusStatsMapper.aggregateDrillBySubject(eq(10L), any(), any())).thenReturn(List.of(
                new FocusStatsMapper.SubjectDrillRow(5L, "高等数学", 20, 3_600_000L, 0, new Date())
        ));
        when(focusStatsMapper.aggregateOj(eq(10L), any(), any())).thenReturn(
                new FocusStatsMapper.OjRangeRow(5, new Date())); // 5 * 180 = 900s
        when(focusStatsMapper.aggregateAssignmentExtra(eq(10L), any(), any())).thenReturn(null);

        FocusStatsVOs.FocusDistributionVO vo = service.getDistribution(10L, "day", "2026-12-09", null, null);

        assertEquals("day", vo.rangeType());
        assertEquals("2026-12-09", vo.startDate());
        assertEquals(9900L, vo.totalDurationSeconds()); // 5400 + 3600 + 900
        assertEquals(3, vo.slices().size());
        assertEquals("背政治", vo.slices().get(0).topic());
        assertEquals(5400L, vo.slices().get(0).durationSeconds());
        assertEquals(54.5, vo.slices().get(0).percentage());
        assertEquals("高等数学刷题", vo.slices().get(1).topic());
        assertEquals("编程题 OJ", vo.slices().get(2).topic());
        assertEquals(4, vo.records().size());
    }

    @Test
    @DisplayName("周/月/自定义时间窗解析正确，且删除他人专注记录被拒绝")
    void windowResolutionAndOwnershipGuard() {
        FocusStatsService.DateWindow week = service.resolveWindow("week", "2026-12-09", null, null);
        assertEquals("2026-12-07", week.start().toString());
        assertEquals("2026-12-13", week.end().toString());

        FocusStatsService.DateWindow month = service.resolveWindow("month", "2026-12-09", null, null);
        assertEquals("2026-12-01", month.start().toString());
        assertEquals("2026-12-31", month.end().toString());

        FocusStatsService.DateWindow custom = service.resolveWindow("custom", null, "2026-12-10", "2026-12-01");
        assertEquals("2026-12-01", custom.start().toString());
        assertEquals("2026-12-10", custom.end().toString());

        CmStudySession other = new CmStudySession();
        other.setId(88L);
        other.setUserId(999L);
        when(studySessionMapper.selectById(88L)).thenReturn(other);

        PracticeException forbidden = assertThrows(PracticeException.class, () -> service.deleteFocusSession(10L, 88L));
        assertEquals(PracticeErrorCode.FORBIDDEN, forbidden.errorCode());
    }
}
