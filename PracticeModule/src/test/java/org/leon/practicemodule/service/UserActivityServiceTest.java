package org.leon.practicemodule.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.DailyRecordAggRow;
import org.leon.practicemodule.mapper.QbExamAttemptMapper;
import org.leon.practicemodule.mapper.QbUserAnswerRecordMapper;
import org.leon.practicemodule.mapper.QbUserFavoriteMapper;
import org.leon.practicemodule.mapper.QbUserWrongMapper;
import org.leon.practicemodule.oj.mapper.DailyOjAggRow;
import org.leon.practicemodule.oj.mapper.OjSubmissionMapper;
import org.leon.practicemodule.pojo.vo.UserActivityVO;
import org.leon.practicemodule.service.impl.UserActivityServiceImpl;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserActivityServiceTest {

    private final QbUserAnswerRecordMapper recordMapper = mock(QbUserAnswerRecordMapper.class);
    private final OjSubmissionMapper ojMapper = mock(OjSubmissionMapper.class);
    private final QbUserWrongMapper wrongMapper = mock(QbUserWrongMapper.class);
    private final QbUserFavoriteMapper favoriteMapper = mock(QbUserFavoriteMapper.class);
    private final QbExamAttemptMapper attemptMapper = mock(QbExamAttemptMapper.class);

    // 固定当前日期 2026-12-09 (GMT+8) 避免跨日/时区导致测试抖动
    private final Clock fixedClock = Clock.fixed(
            Instant.parse("2026-12-09T02:00:00Z"), ZoneId.of("Asia/Shanghai"));

    private final UserActivityService service = new UserActivityServiceImpl(
            recordMapper, ojMapper, wrongMapper, favoriteMapper, attemptMapper, fixedClock);

    @Test
    @DisplayName("默认返回近一年（365天）热力图聚合、学习时长、连续打卡与总览指标")
    void aggregatesRollingYearActivityAndStreaks() {
        when(recordMapper.selectDailyAggByUser(7L)).thenReturn(List.of(
                new DailyRecordAggRow("2025-11-10", 4, 3, 180_000L, 0),
                new DailyRecordAggRow("2026-06-01", 6, 5, 300_000L, 0),
                new DailyRecordAggRow("2026-06-02", 5, 4, 240_000L, 0),
                new DailyRecordAggRow("2026-06-03", 8, 7, 420_000L, 0),
                new DailyRecordAggRow("2026-12-07", 3, 2, 120_000L, 1), // 120s + 45s fallback = 165s
                new DailyRecordAggRow("2026-12-08", 2, 2, 90_000L, 0),
                new DailyRecordAggRow("2026-12-09", 4, 4, 240_000L, 0)
        ));
        when(ojMapper.selectDailyAggByUser(7L)).thenReturn(List.of(
                new DailyOjAggRow("2026-12-09", 2, 1) // +2 count, +1 correct, +360s
        ));
        when(ojMapper.countSolvedProblemsByUser(7L)).thenReturn(1L);
        when(wrongMapper.countWrong(7L, null, 1)).thenReturn(5L);
        when(wrongMapper.countWrong(7L, null, 2)).thenReturn(9L);
        when(favoriteMapper.countAllFavorites(7L)).thenReturn(4L);
        when(attemptMapper.countSubmittedAll(7L)).thenReturn(3L);

        UserActivityVO vo = service.getUserActivity(7L, null);

        assertNull(vo.getYear());
        assertEquals("2025-12-10", vo.getRangeStart());
        assertEquals("2026-12-09", vo.getRangeEnd());
        assertEquals(List.of(2026, 2025), vo.getAvailableYears());

        // 2025-11-10 在近一年窗口外，不进 daily，但计入 all-time summary
        assertEquals(6, vo.getDaily().size());
        assertEquals("2026-06-01", vo.getDaily().get(0).getDate());
        assertEquals("2026-12-09", vo.getDaily().get(5).getDate());
        assertEquals(6, vo.getDaily().get(5).getCount()); // 4题 + 2 OJ
        assertEquals(4, vo.getDaily().get(5).getQuestionCount());
        assertEquals(2, vo.getDaily().get(5).getOjCount());
        assertEquals(5, vo.getDaily().get(5).getCorrectCount()); // 4 + 1 AC
        assertEquals(600L, vo.getDaily().get(5).getDurationSeconds()); // 240s + 360s

        // 2026-12-07 含 1 道未计时题：120s + 45s = 165s
        assertEquals(165L, vo.getDaily().get(3).getDurationSeconds());

        var s = vo.getSummary();
        assertEquals(34L, s.getTotalAnswered()); // 32题 + 2 OJ
        assertEquals(28L, s.getTotalCorrect());  // 27 + 1
        assertEquals(0.82, s.getAccuracyRate());
        assertEquals(1995L, s.getTotalDurationSeconds()); // 180+300+240+420+165+90+600
        assertEquals(30L, s.getRangeAnswered());
        assertEquals(1815L, s.getRangeDurationSeconds());
        assertEquals(11L, s.getWeekAnswered()); // 12-07(3) + 12-08(2) + 12-09(6)
        assertEquals(855L, s.getWeekDurationSeconds()); // 165 + 90 + 600
        assertEquals(3, s.getCurrentStreak()); // 12-07, 12-08, 12-09
        assertEquals(3, s.getLongestStreak());
        assertEquals(6, s.getActiveDays());
        assertEquals(7, s.getTotalActiveDays());
        assertEquals(5L, s.getWrongUnmasteredCount());
        assertEquals(9L, s.getWrongMasteredCount());
        assertEquals(4L, s.getFavoriteCount());
        assertEquals(3L, s.getExamSubmittedCount());
        assertEquals(1L, s.getOjSolvedCount());
        assertEquals(2L, s.getOjSubmitCount());
    }

    @Test
    @DisplayName("指定年份时按自然年 01-01~12-31 过滤，昨天仍计入当前连续打卡")
    void filtersByCalendarYearAndCountsStreakThroughYesterday() {
        when(recordMapper.selectDailyAggByUser(9L)).thenReturn(List.of(
                new DailyRecordAggRow("2025-03-15", 5, 5, 300_000L, 0),
                new DailyRecordAggRow("2026-12-07", 2, 1, 60_000L, 0),
                new DailyRecordAggRow("2026-12-08", 2, 2, 60_000L, 0)
        ));
        when(ojMapper.selectDailyAggByUser(9L)).thenReturn(List.of());
        when(ojMapper.countSolvedProblemsByUser(9L)).thenReturn(0L);
        when(wrongMapper.countWrong(9L, null, 1)).thenReturn(0L);
        when(wrongMapper.countWrong(9L, null, 2)).thenReturn(0L);
        when(favoriteMapper.countAllFavorites(9L)).thenReturn(0L);
        when(attemptMapper.countSubmittedAll(9L)).thenReturn(0L);

        UserActivityVO vo = service.getUserActivity(9L, 2025);

        assertEquals(2025, vo.getYear());
        assertEquals("2025-01-01", vo.getRangeStart());
        assertEquals("2025-12-31", vo.getRangeEnd());
        assertEquals(1, vo.getDaily().size());
        assertEquals("2025-03-15", vo.getDaily().get(0).getDate());
        assertEquals(5L, vo.getSummary().getRangeAnswered());
        assertEquals(2, vo.getSummary().getCurrentStreak()); // 昨天(12-08)+前天(12-07)
    }

    @Test
    @DisplayName("非法年份抛出 BAD_REQUEST")
    void rejectsInvalidYear() {
        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.getUserActivity(7L, 1999));
        assertEquals(PracticeErrorCode.BAD_REQUEST, ex.errorCode());
    }
}
