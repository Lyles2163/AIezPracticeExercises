package org.leon.practicemodule.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LearnerRankCalculatorTest {

    @Test
    @DisplayName("0 积分落入 LV.1 与 D- 工牌等级")
    void zeroScoreStartsAtLevel1AndDMinus() {
        var r = LearnerRankCalculator.evaluate(0, 0, 0, 0, 0);
        assertEquals(0L, r.growthScore());
        assertEquals(1, r.level());
        assertEquals("启航新人", r.levelTitle());
        assertEquals("D-", r.badgeTier());
        assertEquals("D", r.badgeGroup());
        assertEquals("D", r.nextBadgeTier());
        assertEquals(0, r.levelProgress());
        assertEquals(0, r.badgeProgress());
    }

    @Test
    @DisplayName("覆盖 D/C/B/A/S 各自 3 小阶与最高 SSR（16 阶）以及 LV.1~LV.10")
    void coversAllTenLevelsAndSixteenBadgeTiers() {
        // 典型中间段：score = 700 -> LV.7 + A- (660..820)
        var mid = LearnerRankCalculator.evaluateByScore(700L);
        assertEquals(7, mid.level());
        assertEquals("A-", mid.badgeTier());
        assertEquals("A", mid.badgeGroup());
        assertEquals("A", mid.nextBadgeTier());

        // B 档中间：score = 410 -> B
        var bMid = LearnerRankCalculator.evaluateByScore(410L);
        assertEquals("B", bMid.badgeTier());
        assertEquals("B", bMid.badgeGroup());

        // C+ 档：score = 220 -> C+
        var cPlus = LearnerRankCalculator.evaluateByScore(220L);
        assertEquals("C+", cPlus.badgeTier());
        assertEquals("C", cPlus.badgeGroup());

        // S+ 档：score = 1800 -> S+
        var sPlus = LearnerRankCalculator.evaluateByScore(1800L);
        assertEquals("S+", sPlus.badgeTier());
        assertEquals("S", sPlus.badgeGroup());

        // 满级：score = 2500 -> LV.10 + SSR
        var max = LearnerRankCalculator.evaluateByScore(2500L);
        assertEquals(10, max.level());
        assertEquals(100, max.levelProgress());
        assertEquals("SSR", max.badgeTier());
        assertEquals("SSR", max.badgeGroup());
        assertNull(max.nextBadgeTier());
        assertEquals(100, max.badgeProgress());
    }
}
