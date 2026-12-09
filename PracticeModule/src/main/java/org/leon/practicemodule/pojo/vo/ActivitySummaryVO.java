package org.leon.practicemodule.pojo.vo;

import lombok.Data;

/** 个人学习中心总览与当前区间指标 */
@Data
public class ActivitySummaryVO {
    private long totalAnswered;
    private long totalCorrect;
    private double accuracyRate;
    private long totalDurationSeconds;
    private long rangeAnswered;
    private long rangeDurationSeconds;
    private long weekAnswered;
    private long weekDurationSeconds;
    private int currentStreak;
    private int longestStreak;
    private int activeDays;
    private int totalActiveDays;
    private long wrongUnmasteredCount;
    private long wrongMasteredCount;
    private long favoriteCount;
    private long examSubmittedCount;
    private long ojSolvedCount;
    private long ojSubmitCount;
    /** 1~10 级成长体系 + D-/D/D+..S+/SSR 16 阶工牌评级 */
    private long growthScore;
    private int level;
    private String levelTitle;
    private int levelProgress;
    private String badgeTier;
    private String badgeGroup;
    private String nextBadgeTier;
    private int badgeProgress;
}
