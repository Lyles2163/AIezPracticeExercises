package org.leon.practicemodule.service;

/**
 * 1~10 级用户成长等级 + 16 阶工牌等级（D-..D+ / C-..C+ / B-..B+ / A-..A+ / S-..S+ / SSR）统一评定器。
 * 纯函数实现，与前端展示端采用同一套阈值与积分公式。
 */
public final class LearnerRankCalculator {

    public record RankResult(
            long growthScore,
            int level,
            String levelTitle,
            int levelProgress,
            String badgeTier,
            String badgeGroup,
            String nextBadgeTier,
            int badgeProgress
    ) {
    }

    private record LevelTier(int level, long minScore, String title) {
    }

    private record BadgeSpec(String tier, String group, long minScore) {
    }

    private static final LevelTier[] LEVEL_TIERS = {
            new LevelTier(1, 0L, "启航新人"),
            new LevelTier(2, 30L, "刷题新星"),
            new LevelTier(3, 80L, "勤学行者"),
            new LevelTier(4, 160L, "破题先锋"),
            new LevelTier(5, 280L, "考点捕手"),
            new LevelTier(6, 450L, "逻辑锐士"),
            new LevelTier(7, 680L, "题海匠人"),
            new LevelTier(8, 980L, "领航智者"),
            new LevelTier(9, 1380L, "巅峰宗师"),
            new LevelTier(10, 1900L, "登峰传奇")
    };

    private static final BadgeSpec[] BADGE_TIERS = {
            new BadgeSpec("D-", "D", 0L),
            new BadgeSpec("D", "D", 20L),
            new BadgeSpec("D+", "D", 50L),
            new BadgeSpec("C-", "C", 90L),
            new BadgeSpec("C", "C", 145L),
            new BadgeSpec("C+", "C", 215L),
            new BadgeSpec("B-", "B", 300L),
            new BadgeSpec("B", "B", 400L),
            new BadgeSpec("B+", "B", 520L),
            new BadgeSpec("A-", "A", 660L),
            new BadgeSpec("A", "A", 820L),
            new BadgeSpec("A+", "A", 1000L),
            new BadgeSpec("S-", "S", 1220L),
            new BadgeSpec("S", "S", 1480L),
            new BadgeSpec("S+", "S", 1780L),
            new BadgeSpec("SSR", "SSR", 2150L)
    };

    private LearnerRankCalculator() {
    }

    public static long computeGrowthScore(long totalAnswered,
                                          long totalCorrect,
                                          long totalDurationSeconds,
                                          long ojSolvedCount,
                                          int longestStreak) {
        return Math.max(0L, totalAnswered) * 2L
                + Math.max(0L, totalCorrect)
                + Math.max(0L, totalDurationSeconds) / 120L
                + Math.max(0L, ojSolvedCount) * 15L
                + Math.max(0, longestStreak) * 5L;
    }

    public static RankResult evaluate(long totalAnswered,
                                      long totalCorrect,
                                      long totalDurationSeconds,
                                      long ojSolvedCount,
                                      int longestStreak) {
        long score = computeGrowthScore(totalAnswered, totalCorrect, totalDurationSeconds, ojSolvedCount, longestStreak);
        return evaluateByScore(score);
    }

    public static RankResult evaluateByScore(long rawScore) {
        long score = Math.max(0L, rawScore);

        int lvIdx = 0;
        for (int i = 0; i < LEVEL_TIERS.length; i++) {
            if (score >= LEVEL_TIERS[i].minScore()) {
                lvIdx = i;
            }
        }
        LevelTier lv = LEVEL_TIERS[lvIdx];
        int levelProgress = 100;
        if (lvIdx + 1 < LEVEL_TIERS.length) {
            long span = LEVEL_TIERS[lvIdx + 1].minScore() - lv.minScore();
            levelProgress = span <= 0 ? 100 : (int) Math.min(100L, Math.max(0L, ((score - lv.minScore()) * 100L) / span));
        }

        int bIdx = 0;
        for (int i = 0; i < BADGE_TIERS.length; i++) {
            if (score >= BADGE_TIERS[i].minScore()) {
                bIdx = i;
            }
        }
        BadgeSpec badge = BADGE_TIERS[bIdx];
        String nextBadge = null;
        int badgeProgress = 100;
        if (bIdx + 1 < BADGE_TIERS.length) {
            nextBadge = BADGE_TIERS[bIdx + 1].tier();
            long span = BADGE_TIERS[bIdx + 1].minScore() - badge.minScore();
            badgeProgress = span <= 0 ? 100 : (int) Math.min(100L, Math.max(0L, ((score - badge.minScore()) * 100L) / span));
        }

        return new RankResult(
                score,
                lv.level(),
                lv.title(),
                levelProgress,
                badge.tier(),
                badge.group(),
                nextBadge,
                badgeProgress
        );
    }
}
