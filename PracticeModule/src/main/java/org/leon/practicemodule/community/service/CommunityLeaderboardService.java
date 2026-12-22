package org.leon.practicemodule.community.service;

import org.leon.practicemodule.cache.CacheInvalidator;
import org.leon.practicemodule.cache.CacheKeys;
import org.leon.practicemodule.cache.PracticeCache;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmStudySessionMapper;
import org.leon.practicemodule.community.mapper.CommunityLeaderboardMapper;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CmStudySession;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.service.LearnerRankCalculator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 班级双维度排行榜（刷题时长 vs 学习时长）与专注学习时长打卡服务。
 *
 * 口径说明：
 * - 刷题时长 = 题库刷题真实用时（单题封顶10分钟，无用时兜底45秒）+ OJ提交估算（180秒/次）+ 班级自定义练习额外用时；
 * - 学习时长 = 刷题时长 + 专注学习打卡记录（cm_study_session）时长。
 */
@Service
public class CommunityLeaderboardService {

    private static final long UNTIMED_QUESTION_FALLBACK_MS = 45_000L;
    private static final long OJ_SUBMISSION_DURATION_SEC = 180L;
    private static final int MAX_STUDY_CHECKIN_SEC = 4 * 3600;

    private final CmClassMemberMapper memberMapper;
    private final CommunityLeaderboardMapper leaderboardMapper;
    private final CmStudySessionMapper studySessionMapper;
    private final CommunityUserHelper userHelper;
    private final Clock clock;

    @Autowired(required = false)
    private PracticeCache cache;

    @Autowired(required = false)
    private CacheInvalidator invalidator;

    @Autowired
    public CommunityLeaderboardService(CmClassMemberMapper memberMapper,
                                       CommunityLeaderboardMapper leaderboardMapper,
                                       CmStudySessionMapper studySessionMapper,
                                       CommunityUserHelper userHelper) {
        this(memberMapper, leaderboardMapper, studySessionMapper, userHelper, Clock.systemDefaultZone());
    }

    public CommunityLeaderboardService(CmClassMemberMapper memberMapper,
                                       CommunityLeaderboardMapper leaderboardMapper,
                                       CmStudySessionMapper studySessionMapper,
                                       CommunityUserHelper userHelper,
                                       Clock clock) {
        this.memberMapper = memberMapper;
        this.leaderboardMapper = leaderboardMapper;
        this.studySessionMapper = studySessionMapper;
        this.userHelper = userHelper;
        this.clock = clock;
    }

    public CommunityVOs.LeaderboardVO getClassLeaderboard(Long userId,
                                                          Long classId,
                                                          String rawMetric,
                                                          String rawPeriod) {
        // 权限校验必须先于缓存，不能让命中缓存绕过成员/私密班判定
        userHelper.requireMember(classId, userId);
        String metric = normalizeMetric(rawMetric);
        String period = normalizePeriod(rawPeriod);
        // isMe / myRank 与当前用户相关，key 带 userId
        String key = CacheKeys.LEADERBOARD + classId + ":" + metric + ":" + period + ":u" + userId;
        if (cache != null) {
            CommunityVOs.LeaderboardVO cached = cache.get(key, CommunityVOs.LeaderboardVO.class);
            if (cached != null) {
                return cached;
            }
        }
        List<CmClassMember> members = memberMapper.selectByClass(classId);
        if (members == null) members = Collections.emptyList();
        CommunityVOs.LeaderboardVO result = buildBoardForMembers(classId, userId, members, metric, period);
        if (cache != null) {
            cache.set(key, result, CacheKeys.STATS_TTL);
        }
        return result;
    }

    public CommunityVOs.LeaderboardVO buildBoardForMembers(Long classId,
                                                           Long currentUserId,
                                                           List<CmClassMember> members,
                                                           String rawMetric,
                                                           String rawPeriod) {
        String metric = normalizeMetric(rawMetric);
        String period = normalizePeriod(rawPeriod);
        Date since = resolveSince(period);

        if (members == null || members.isEmpty()) {
            return new CommunityVOs.LeaderboardVO(classId, metric, period, null, 0, 0L, 0L, List.of());
        }

        List<Long> userIds = members.stream().map(CmClassMember::getUserId).distinct().toList();
        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(userIds);

        Map<Long, CommunityLeaderboardMapper.AnswerAggRow> ansMap = new HashMap<>();
        List<CommunityLeaderboardMapper.AnswerAggRow> ansRows = leaderboardMapper.aggregateAnswers(userIds, since);
        if (ansRows != null) {
            for (CommunityLeaderboardMapper.AnswerAggRow r : ansRows) ansMap.put(r.userId(), r);
        }

        Map<Long, CommunityLeaderboardMapper.OjAggRow> ojMap = new HashMap<>();
        List<CommunityLeaderboardMapper.OjAggRow> ojRows = leaderboardMapper.aggregateOj(userIds, since);
        if (ojRows != null) {
            for (CommunityLeaderboardMapper.OjAggRow r : ojRows) ojMap.put(r.userId(), r);
        }

        Map<Long, CommunityLeaderboardMapper.AssignmentSubAggRow> subMap = new HashMap<>();
        List<CommunityLeaderboardMapper.AssignmentSubAggRow> subRows =
                leaderboardMapper.aggregateClassAssignments(classId, userIds, since);
        if (subRows != null) {
            for (CommunityLeaderboardMapper.AssignmentSubAggRow r : subRows) subMap.put(r.userId(), r);
        }

        Map<Long, CommunityLeaderboardMapper.StudySessionAggRow> studyMap = new HashMap<>();
        List<CommunityLeaderboardMapper.StudySessionAggRow> studyRows =
                leaderboardMapper.aggregateStudySessions(userIds, since);
        if (studyRows != null) {
            for (CommunityLeaderboardMapper.StudySessionAggRow r : studyRows) studyMap.put(r.userId(), r);
        }

        record RawEntry(
                Long userId,
                String username,
                String displayName,
                String avatarUrl,
                String classRole,
                String badgeTier,
                int level,
                long drillDurationSeconds,
                long studyDurationSeconds,
                long answeredCount,
                long correctCount,
                double accuracyRate,
                long ojSolvedCount,
                int assignmentDoneCount,
                int studySessionCount
        ) {
        }

        List<RawEntry> rawList = new ArrayList<>(members.size());
        long totalDrill = 0L;
        long totalStudy = 0L;

        for (CmClassMember m : members) {
            Long uid = m.getUserId();
            CommunityVOs.UserBriefVO brief = briefs.getOrDefault(uid, CommunityUserHelper.fallbackBrief(uid));
            CommunityLeaderboardMapper.AnswerAggRow ans = ansMap.get(uid);
            CommunityLeaderboardMapper.OjAggRow oj = ojMap.get(uid);
            CommunityLeaderboardMapper.AssignmentSubAggRow sub = subMap.get(uid);
            CommunityLeaderboardMapper.StudySessionAggRow study = studyMap.get(uid);

            long qbTotal = ans == null ? 0L : Math.max(0L, ans.totalCount());
            long qbCorrect = ans == null ? 0L : Math.max(0L, ans.correctCount());
            long qbMs = ans == null ? 0L : (Math.max(0L, ans.recordedDurationMs())
                    + Math.max(0L, ans.untimedCount()) * UNTIMED_QUESTION_FALLBACK_MS);
            long qbSec = qbMs <= 0 ? 0L : Math.max(1L, Math.round(qbMs / 1000.0));

            long ojSubmits = oj == null ? 0L : Math.max(0L, oj.submitCount());
            long ojAccepted = oj == null ? 0L : Math.max(0L, oj.acceptedCount());
            long ojSolved = oj == null ? 0L : Math.max(0L, oj.solvedProblems());
            long ojSec = ojSubmits * OJ_SUBMISSION_DURATION_SEC;

            int assignDone = sub == null ? 0 : Math.max(0, sub.doneCount());
            long assignExtraSec = sub == null ? 0L : Math.max(0L, sub.extraDurationSeconds());

            int studySessions = study == null ? 0 : Math.max(0, study.sessionCount());
            long studyExtraSec = study == null ? 0L : Math.max(0L, study.durationSeconds());

            long drillSec = qbSec + ojSec + assignExtraSec;
            long studySec = drillSec + studyExtraSec;
            long answered = qbTotal + ojSubmits;
            long correct = qbCorrect + ojAccepted;
            double acc = CommunityUserHelper.accuracy(correct, answered);

            LearnerRankCalculator.RankResult rankResult = LearnerRankCalculator.evaluate(
                    answered, correct, studySec, ojSolved, 0);

            totalDrill += drillSec;
            totalStudy += studySec;

            rawList.add(new RawEntry(
                    uid,
                    brief.username(),
                    brief.displayName(),
                    brief.avatarUrl(),
                    m.getRole(),
                    rankResult.badgeTier(),
                    rankResult.level(),
                    drillSec,
                    studySec,
                    answered,
                    correct,
                    acc,
                    ojSolved,
                    assignDone,
                    studySessions
            ));
        }

        Comparator<RawEntry> comparator = "study".equals(metric)
                ? Comparator.comparingLong(RawEntry::studyDurationSeconds).reversed()
                .thenComparing(Comparator.comparingLong(RawEntry::drillDurationSeconds).reversed())
                .thenComparing(Comparator.comparingLong(RawEntry::answeredCount).reversed())
                .thenComparingLong(RawEntry::userId)
                : Comparator.comparingLong(RawEntry::drillDurationSeconds).reversed()
                .thenComparing(Comparator.comparingLong(RawEntry::studyDurationSeconds).reversed())
                .thenComparing(Comparator.comparingLong(RawEntry::answeredCount).reversed())
                .thenComparingLong(RawEntry::userId);
        rawList.sort(comparator);

        List<CommunityVOs.LeaderboardEntryVO> entries = new ArrayList<>(rawList.size());
        Integer myRank = null;
        for (int i = 0; i < rawList.size(); i++) {
            RawEntry r = rawList.get(i);
            int rankNo = i + 1;
            boolean isMe = currentUserId != null && currentUserId.equals(r.userId());
            if (isMe) myRank = rankNo;
            entries.add(new CommunityVOs.LeaderboardEntryVO(
                    rankNo,
                    r.userId(),
                    r.username(),
                    r.displayName(),
                    r.avatarUrl(),
                    r.classRole(),
                    r.badgeTier(),
                    r.level(),
                    r.drillDurationSeconds(),
                    r.studyDurationSeconds(),
                    r.answeredCount(),
                    r.correctCount(),
                    r.accuracyRate(),
                    r.ojSolvedCount(),
                    r.assignmentDoneCount(),
                    r.studySessionCount(),
                    isMe
            ));
        }

        return new CommunityVOs.LeaderboardVO(
                classId, metric, period, myRank, entries.size(), totalDrill, totalStudy, entries);
    }

    public CommunityVOs.StudyCheckinVO checkinStudy(Long userId, CommunityRequests.StudyCheckinReq req) {
        if (req == null || req.durationSeconds() == null || req.durationSeconds() <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "学习时长必须大于 0 秒");
        }
        int sec = Math.min(req.durationSeconds(), MAX_STUDY_CHECKIN_SEC);
        Long classId = req.classId();
        if (classId != null) {
            userHelper.requireMember(classId, userId);
        }
        String topic = req.topic() == null ? null : req.topic().trim();
        if (topic != null && topic.length() > 100) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "学习主题最多 100 字");
        }

        CmStudySession session = new CmStudySession();
        session.setUserId(userId);
        session.setClassId(classId);
        session.setDurationSeconds(sec);
        session.setTopic(topic == null || topic.isEmpty() ? "专注学习打卡" : topic);
        session.setCreatedAt(Date.from(Instant.now(clock)));
        studySessionMapper.insert(session);
        if (invalidator != null) {
            invalidator.onClassChanged(classId);
            invalidator.onUserActivityChanged(userId);
        }

        return new CommunityVOs.StudyCheckinVO(
                session.getId(),
                session.getClassId(),
                session.getDurationSeconds(),
                session.getTopic(),
                CommunityUserHelper.toMillis(session.getCreatedAt())
        );
    }

    static String normalizeMetric(String raw) {
        if (raw == null) return "drill";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return "study".equals(lower) ? "study" : "drill";
    }

    static String normalizePeriod(String raw) {
        if (raw == null) return "week";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "month", "all" -> lower;
            default -> "week";
        };
    }

    private Date resolveSince(String period) {
        if ("all".equals(period)) {
            return null;
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate start = "month".equals(period) ? today.minusDays(29) : today.minusDays(6);
        return Date.from(start.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }
}
