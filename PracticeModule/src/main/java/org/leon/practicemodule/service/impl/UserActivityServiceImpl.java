package org.leon.practicemodule.service.impl;

import org.leon.practicemodule.cache.CacheKeys;
import org.leon.practicemodule.cache.PracticeCache;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.DailyRecordAggRow;
import org.leon.practicemodule.mapper.QbExamAttemptMapper;
import org.leon.practicemodule.mapper.QbUserAnswerRecordMapper;
import org.leon.practicemodule.mapper.QbUserFavoriteMapper;
import org.leon.practicemodule.mapper.QbUserWrongMapper;
import org.leon.practicemodule.oj.mapper.DailyOjAggRow;
import org.leon.practicemodule.oj.mapper.OjSubmissionMapper;
import org.leon.practicemodule.pojo.vo.ActivitySummaryVO;
import org.leon.practicemodule.pojo.vo.DailyActivityVO;
import org.leon.practicemodule.pojo.vo.UserActivityVO;
import org.leon.practicemodule.service.LearnerRankCalculator;
import org.leon.practicemodule.service.UserActivityService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 聚合个人刷题日历（GitHub 风格热力图）与学习时长、连续打卡和跨科目统计。
 * 所有聚合在单用户维度一次性按日 GROUP BY 查出，零 N+1。
 */
@Service
public class UserActivityServiceImpl implements UserActivityService {

    private static final int MIN_SUPPORTED_YEAR = 2020;
    /** 历史未记录 duration_ms 的单题默认估算时长：45 秒 */
    private static final long UNTIMED_QUESTION_FALLBACK_MS = 45_000L;
    /** 单次 OJ 提交估算编写与调试时长：3 分钟 */
    private static final long OJ_SUBMISSION_DURATION_MS = 180_000L;

    private final QbUserAnswerRecordMapper recordMapper;
    private final OjSubmissionMapper ojMapper;
    private final QbUserWrongMapper wrongMapper;
    private final QbUserFavoriteMapper favoriteMapper;
    private final QbExamAttemptMapper attemptMapper;
    private final Clock clock;

    /** 可选注入：单测构造的服务没有缓存 bean，行为退化为原样查库 */
    @Autowired(required = false)
    private PracticeCache cache;

    @Autowired
    public UserActivityServiceImpl(QbUserAnswerRecordMapper recordMapper,
                                   OjSubmissionMapper ojMapper,
                                   QbUserWrongMapper wrongMapper,
                                   QbUserFavoriteMapper favoriteMapper,
                                   QbExamAttemptMapper attemptMapper) {
        this(recordMapper, ojMapper, wrongMapper, favoriteMapper, attemptMapper, Clock.systemDefaultZone());
    }

    public UserActivityServiceImpl(QbUserAnswerRecordMapper recordMapper,
                                   OjSubmissionMapper ojMapper,
                                   QbUserWrongMapper wrongMapper,
                                   QbUserFavoriteMapper favoriteMapper,
                                   QbExamAttemptMapper attemptMapper,
                                   Clock clock) {
        this.recordMapper = recordMapper;
        this.ojMapper = ojMapper;
        this.wrongMapper = wrongMapper;
        this.favoriteMapper = favoriteMapper;
        this.attemptMapper = attemptMapper;
        this.clock = clock;
    }

    @Override
    public UserActivityVO getUserActivity(Long userId, Integer year) {
        LocalDate today = LocalDate.now(clock);
        int currentYear = today.getYear();
        if (year != null && (year < MIN_SUPPORTED_YEAR || year > currentYear + 1)) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "年份参数不合法");
        }

        String cacheKey = userId == null ? null : CacheKeys.activity(userId, year);
        if (cache != null && cacheKey != null) {
            UserActivityVO cached = cache.get(cacheKey, UserActivityVO.class);
            if (cached != null) {
                return cached;
            }
        }

        LocalDate rangeStart = year == null ? today.minusDays(364) : LocalDate.of(year, 1, 1);
        LocalDate rangeEnd = year == null ? today : LocalDate.of(year, 12, 31);
        LocalDate weekStart = today.minusDays(6);

        TreeMap<LocalDate, DayAccumulator> byDay = new TreeMap<>();
        long ojSubmitTotal = 0L;

        List<DailyRecordAggRow> recordRows = recordMapper.selectDailyAggByUser(userId);
        if (recordRows != null) {
            for (DailyRecordAggRow row : recordRows) {
                LocalDate date = parseDay(row.day());
                if (date == null) continue;
                DayAccumulator acc = byDay.computeIfAbsent(date, d -> new DayAccumulator());
                acc.questionCount += Math.max(0, row.totalCount());
                acc.correctCount += Math.max(0, row.correctCount());
                long recordedMs = Math.max(0L, row.recordedDurationMs());
                long fallbackMs = Math.max(0, row.untimedCount()) * UNTIMED_QUESTION_FALLBACK_MS;
                acc.durationMs += recordedMs + fallbackMs;
            }
        }

        List<DailyOjAggRow> ojRows = ojMapper.selectDailyAggByUser(userId);
        if (ojRows != null) {
            for (DailyOjAggRow row : ojRows) {
                LocalDate date = parseDay(row.day());
                if (date == null) continue;
                int submits = Math.max(0, row.submitCount());
                int accepted = Math.max(0, row.acceptedCount());
                ojSubmitTotal += submits;
                DayAccumulator acc = byDay.computeIfAbsent(date, d -> new DayAccumulator());
                acc.ojCount += submits;
                acc.correctCount += accepted;
                acc.durationMs += submits * OJ_SUBMISSION_DURATION_MS;
            }
        }

        TreeSet<Integer> years = new TreeSet<>(Comparator.reverseOrder());
        years.add(currentYear);
        years.add(currentYear - 1);
        if (year != null) {
            years.add(year);
        }

        long totalAnswered = 0L;
        long totalCorrect = 0L;
        long totalDurationSeconds = 0L;
        long rangeAnswered = 0L;
        long rangeDurationSeconds = 0L;
        long weekAnswered = 0L;
        long weekDurationSeconds = 0L;
        List<DailyActivityVO> dailyInRange = new ArrayList<>();

        for (Map.Entry<LocalDate, DayAccumulator> entry : byDay.entrySet()) {
            LocalDate date = entry.getKey();
            DayAccumulator acc = entry.getValue();
            int dayCount = acc.questionCount + acc.ojCount;
            if (dayCount <= 0) {
                continue;
            }
            years.add(date.getYear());
            long dayDurationSec = acc.durationMs <= 0 ? 0L : Math.max(1L, Math.round(acc.durationMs / 1000.0));

            totalAnswered += dayCount;
            totalCorrect += acc.correctCount;
            totalDurationSeconds += dayDurationSec;

            if (!date.isBefore(weekStart) && !date.isAfter(today)) {
                weekAnswered += dayCount;
                weekDurationSeconds += dayDurationSec;
            }
            if (!date.isBefore(rangeStart) && !date.isAfter(rangeEnd)) {
                rangeAnswered += dayCount;
                rangeDurationSeconds += dayDurationSec;
                dailyInRange.add(new DailyActivityVO(
                        date.toString(),
                        dayCount,
                        acc.questionCount,
                        acc.correctCount,
                        acc.ojCount,
                        dayDurationSec
                ));
            }
        }

        int[] streaks = computeStreaks(byDay.keySet(), today);

        ActivitySummaryVO summary = new ActivitySummaryVO();
        summary.setTotalAnswered(totalAnswered);
        summary.setTotalCorrect(totalCorrect);
        summary.setAccuracyRate(SubjectServiceImpl.accuracy(totalCorrect, totalAnswered));
        summary.setTotalDurationSeconds(totalDurationSeconds);
        summary.setRangeAnswered(rangeAnswered);
        summary.setRangeDurationSeconds(rangeDurationSeconds);
        summary.setWeekAnswered(weekAnswered);
        summary.setWeekDurationSeconds(weekDurationSeconds);
        summary.setCurrentStreak(streaks[0]);
        summary.setLongestStreak(streaks[1]);
        summary.setActiveDays(dailyInRange.size());
        summary.setTotalActiveDays(byDay.size());
        summary.setWrongUnmasteredCount(wrongMapper.countWrong(userId, null, 1));
        summary.setWrongMasteredCount(wrongMapper.countWrong(userId, null, 2));
        summary.setFavoriteCount(favoriteMapper.countAllFavorites(userId));
        summary.setExamSubmittedCount(attemptMapper.countSubmittedAll(userId));
        long ojSolved = ojMapper.countSolvedProblemsByUser(userId);
        summary.setOjSolvedCount(ojSolved);
        summary.setOjSubmitCount(ojSubmitTotal);

        var rank = LearnerRankCalculator.evaluate(
                totalAnswered, totalCorrect, totalDurationSeconds, ojSolved, streaks[1]);
        summary.setGrowthScore(rank.growthScore());
        summary.setLevel(rank.level());
        summary.setLevelTitle(rank.levelTitle());
        summary.setLevelProgress(rank.levelProgress());
        summary.setBadgeTier(rank.badgeTier());
        summary.setBadgeGroup(rank.badgeGroup());
        summary.setNextBadgeTier(rank.nextBadgeTier());
        summary.setBadgeProgress(rank.badgeProgress());

        UserActivityVO vo = new UserActivityVO();
        vo.setYear(year);
        vo.setRangeStart(rangeStart.toString());
        vo.setRangeEnd(rangeEnd.toString());
        vo.setAvailableYears(new ArrayList<>(years));
        vo.setSummary(summary);
        vo.setDaily(dailyInRange);
        if (cache != null && cacheKey != null) {
            cache.set(cacheKey, vo, CacheKeys.STATS_TTL);
        }
        return vo;
    }

    private static LocalDate parseDay(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    /** 返回 [currentStreak, longestStreak]；今天或昨天有记录都算当前连续打卡不断档 */
    private static int[] computeStreaks(Set<LocalDate> activeDates, LocalDate today) {
        if (activeDates.isEmpty()) {
            return new int[]{0, 0};
        }
        int longest = 0;
        int run = 0;
        LocalDate prev = null;
        for (LocalDate d : activeDates) {
            if (prev != null && prev.plusDays(1).equals(d)) {
                run++;
            } else {
                run = 1;
            }
            if (run > longest) {
                longest = run;
            }
            prev = d;
        }

        int current = 0;
        LocalDate cursor = activeDates.contains(today) ? today
                : (activeDates.contains(today.minusDays(1)) ? today.minusDays(1) : null);
        while (cursor != null && activeDates.contains(cursor)) {
            current++;
            cursor = cursor.minusDays(1);
        }
        return new int[]{current, longest};
    }

    private static final class DayAccumulator {
        int questionCount;
        int ojCount;
        int correctCount;
        long durationMs;
    }
}
