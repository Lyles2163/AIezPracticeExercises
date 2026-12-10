package org.leon.practicemodule.service;

import org.leon.practicemodule.community.mapper.CmStudySessionMapper;
import org.leon.practicemodule.community.pojo.CmStudySession;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.FocusStatsMapper;
import org.leon.practicemodule.pojo.vo.FocusStatsVOs;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 个人中心「专注时长分布」统计服务：
 * 支持 日 / 周 / 月 / 自定义 四个统计周期，汇总自主专注打卡 + 按科目刷题 + OJ 编程 + 班级自编练习。
 */
@Service
public class FocusStatsService {

    public static final int FALLBACK_ANSWER_SEC = 45;
    public static final int OJ_SUBMIT_SEC = 180;
    public static final int MAX_SINGLE_SESSION_SEC = 28800; // 单条专注记录上限 8 小时
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;

    private final FocusStatsMapper focusStatsMapper;
    private final CmStudySessionMapper studySessionMapper;
    private final Clock clock;

    @Autowired
    public FocusStatsService(FocusStatsMapper focusStatsMapper,
                             CmStudySessionMapper studySessionMapper) {
        this(focusStatsMapper, studySessionMapper, Clock.systemDefaultZone());
    }

    public FocusStatsService(FocusStatsMapper focusStatsMapper,
                             CmStudySessionMapper studySessionMapper,
                             Clock clock) {
        this.focusStatsMapper = focusStatsMapper;
        this.studySessionMapper = studySessionMapper;
        this.clock = clock;
    }

    public FocusStatsVOs.FocusDistributionVO getDistribution(Long userId,
                                                             String rawRangeType,
                                                             String rawDate,
                                                             String rawStartDate,
                                                             String rawEndDate) {
        DateWindow window = resolveWindow(rawRangeType, rawDate, rawStartDate, rawEndDate);
        ZoneId zone = clock.getZone();
        Date startDt = Date.from(window.start().atStartOfDay(zone).toInstant());
        Date endDt = Date.from(window.end().plusDays(1).atStartOfDay(zone).toInstant());

        List<CmStudySession> studySessions = safeList(focusStatsMapper.selectStudySessions(userId, startDt, endDt));
        List<FocusStatsMapper.SubjectDrillRow> drills = safeList(focusStatsMapper.aggregateDrillBySubject(userId, startDt, endDt));
        FocusStatsMapper.OjRangeRow oj = focusStatsMapper.aggregateOj(userId, startDt, endDt);
        FocusStatsMapper.AssignmentRangeRow assign = focusStatsMapper.aggregateAssignmentExtra(userId, startDt, endDt);

        Map<String, Bucket> buckets = new LinkedHashMap<>();
        List<FocusStatsVOs.FocusRecordVO> records = new ArrayList<>();

        // 1. 自主专注打卡记录（每条单独入明细，按 topic 归入饼图）
        for (CmStudySession s : studySessions) {
            long sec = s.getDurationSeconds() == null ? 0L : Math.max(0L, s.getDurationSeconds());
            if (sec <= 0) continue;
            String topic = (s.getTopic() == null || s.getTopic().isBlank()) ? "专注自习" : s.getTopic().trim();
            Bucket b = buckets.computeIfAbsent("STUDY:" + topic, k -> new Bucket(topic, "STUDY"));
            b.add(sec, 1);
            records.add(new FocusStatsVOs.FocusRecordVO(
                    s.getId(),
                    topic,
                    "STUDY",
                    sec,
                    s.getCreatedAt() == null ? null : s.getCreatedAt().getTime(),
                    true
            ));
        }

        // 2. 题库按科目刷题时长
        for (FocusStatsMapper.SubjectDrillRow r : drills) {
            long recordedSec = Math.max(0L, r.recordedDurationMs()) / 1000L;
            long untimedSec = Math.max(0L, r.untimedCount()) * FALLBACK_ANSWER_SEC;
            long sec = recordedSec + untimedSec;
            if (sec <= 0) continue;
            String subj = (r.subjectName() == null || r.subjectName().isBlank()) ? "题库刷题" : r.subjectName().trim();
            String label = subj.endsWith("练习") || subj.endsWith("刷题") ? subj : (subj + "刷题");
            Bucket b = buckets.computeIfAbsent("DRILL:" + label, k -> new Bucket(label, "DRILL"));
            b.add(sec, (int) Math.max(1L, r.answerCount()));
            records.add(new FocusStatsVOs.FocusRecordVO(
                    null,
                    label + "（" + r.answerCount() + "题）",
                    "DRILL",
                    sec,
                    r.latestAt() == null ? null : r.latestAt().getTime(),
                    false
            ));
        }

        // 3. 编程题 OJ 练习时长
        if (oj != null && oj.submitCount() > 0) {
            long sec = oj.submitCount() * OJ_SUBMIT_SEC;
            Bucket b = buckets.computeIfAbsent("OJ:编程题 OJ", k -> new Bucket("编程题 OJ", "OJ"));
            b.add(sec, (int) oj.submitCount());
            records.add(new FocusStatsVOs.FocusRecordVO(
                    null,
                    "编程题 OJ（" + oj.submitCount() + "次提交）",
                    "OJ",
                    sec,
                    oj.latestAt() == null ? null : oj.latestAt().getTime(),
                    false
            ));
        }

        // 4. 班级自编练习时长（非题库题，避免双算）
        if (assign != null && assign.extraDurationSeconds() > 0) {
            long sec = assign.extraDurationSeconds();
            Bucket b = buckets.computeIfAbsent("ASSIGNMENT:班级练习", k -> new Bucket("班级练习", "ASSIGNMENT"));
            b.add(sec, (int) Math.max(1L, assign.subCount()));
            records.add(new FocusStatsVOs.FocusRecordVO(
                    null,
                    "班级随堂练习（" + assign.subCount() + "份）",
                    "ASSIGNMENT",
                    sec,
                    assign.latestAt() == null ? null : assign.latestAt().getTime(),
                    false
            ));
        }

        List<Bucket> sorted = new ArrayList<>(buckets.values());
        sorted.sort(Comparator.comparingLong((Bucket b) -> b.durationSeconds).reversed());

        long totalSeconds = 0L;
        for (Bucket b : sorted) {
            totalSeconds += b.durationSeconds;
        }

        List<FocusStatsVOs.FocusSliceVO> slices = new ArrayList<>(sorted.size());
        for (Bucket b : sorted) {
            double pct = totalSeconds <= 0
                    ? 0.0
                    : BigDecimal.valueOf(b.durationSeconds * 100.0)
                    .divide(BigDecimal.valueOf(totalSeconds), 1, RoundingMode.HALF_UP)
                    .doubleValue();
            slices.add(new FocusStatsVOs.FocusSliceVO(
                    b.topic,
                    b.sourceType,
                    b.durationSeconds,
                    pct,
                    b.sessionCount
            ));
        }

        records.sort(Comparator.comparingLong(
                (FocusStatsVOs.FocusRecordVO r) -> r.occurredAt() == null ? 0L : r.occurredAt()).reversed());

        return new FocusStatsVOs.FocusDistributionVO(
                window.rangeType(),
                window.start().format(DATE_FMT),
                window.end().format(DATE_FMT),
                window.label(),
                totalSeconds,
                records.size(),
                slices,
                records
        );
    }

    @Transactional
    public FocusStatsVOs.FocusRecordVO createFocusSession(Long userId, FocusStatsVOs.CreateFocusSessionReq req) {
        if (req == null || req.durationSeconds() == null || req.durationSeconds() < 60) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "专注时长至少需要 1 分钟（60 秒）");
        }
        String topic = req.topic() == null ? "" : req.topic().trim();
        if (topic.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请填写专注事项名称（如：背政治、看高数网课）");
        }
        if (topic.length() > 60) {
            topic = topic.substring(0, 60);
        }
        int sec = Math.min(req.durationSeconds(), MAX_SINGLE_SESSION_SEC);

        Date occurredAt = new Date(clock.millis());
        if (req.occurredDate() != null && !req.occurredDate().isBlank()) {
            LocalDate targetDay = parseDateOrNull(req.occurredDate());
            if (targetDay == null) {
                throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "日期格式应为 yyyy-MM-dd");
            }
            LocalDate today = LocalDate.now(clock);
            if (!targetDay.equals(today)) {
                // 补录历史或指定日期时，默认落在当天 12:00 以确保落在该日时间窗内
                occurredAt = Date.from(targetDay.atTime(LocalTime.NOON).atZone(clock.getZone()).toInstant());
            }
        }

        CmStudySession session = new CmStudySession();
        session.setUserId(userId);
        session.setClassId(null);
        session.setDurationSeconds(sec);
        session.setTopic(topic);
        session.setCreatedAt(occurredAt);
        studySessionMapper.insert(session);

        return new FocusStatsVOs.FocusRecordVO(
                session.getId(),
                topic,
                "STUDY",
                sec,
                occurredAt.getTime(),
                true
        );
    }

    @Transactional
    public void deleteFocusSession(Long userId, Long sessionId) {
        if (sessionId == null || sessionId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "专注记录 ID 无效");
        }
        CmStudySession existing = studySessionMapper.selectById(sessionId);
        if (existing == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "专注记录不存在");
        }
        if (!userId.equals(existing.getUserId())) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "只能删除自己的专注记录");
        }
        studySessionMapper.deleteById(sessionId);
    }

    // ==================== 日期窗口解析 ====================

    record DateWindow(String rangeType, LocalDate start, LocalDate end, String label) {
    }

    DateWindow resolveWindow(String rawType, String rawDate, String rawStart, String rawEnd) {
        String type = rawType == null ? "day" : rawType.trim().toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now(clock);
        LocalDate anchor = parseDateOrNull(rawDate);
        if (anchor == null) anchor = today;

        return switch (type) {
            case "week" -> {
                LocalDate monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                LocalDate sunday = monday.plusDays(6);
                String label = String.format("%d-%02d-%02d ~ %02d-%02d",
                        monday.getYear(), monday.getMonthValue(), monday.getDayOfMonth(),
                        sunday.getMonthValue(), sunday.getDayOfMonth());
                yield new DateWindow("week", monday, sunday, label);
            }
            case "month" -> {
                LocalDate first = anchor.withDayOfMonth(1);
                LocalDate last = anchor.withDayOfMonth(anchor.lengthOfMonth());
                String label = String.format("%d-%02d", first.getYear(), first.getMonthValue());
                yield new DateWindow("month", first, last, label);
            }
            case "custom" -> {
                LocalDate s = parseDateOrNull(rawStart);
                LocalDate e = parseDateOrNull(rawEnd);
                if (s == null) s = today.minusDays(6);
                if (e == null) e = today;
                if (e.isBefore(s)) {
                    LocalDate tmp = s;
                    s = e;
                    e = tmp;
                }
                if (ChronoUnit.DAYS.between(s, e) > 366) {
                    s = e.minusDays(366);
                }
                String label = s.equals(e) ? s.format(DATE_FMT) : (s.format(DATE_FMT) + " ~ " + e.format(DATE_FMT));
                yield new DateWindow("custom", s, e, label);
            }
            default -> new DateWindow("day", anchor, anchor, anchor.format(DATE_FMT));
        };
    }

    private static LocalDate parseDateOrNull(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.trim(), DATE_FMT);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static final class Bucket {
        final String topic;
        final String sourceType;
        long durationSeconds;
        int sessionCount;

        Bucket(String topic, String sourceType) {
            this.topic = topic;
            this.sourceType = sourceType;
        }

        void add(long sec, int count) {
            this.durationSeconds += sec;
            this.sessionCount += count;
        }
    }
}
