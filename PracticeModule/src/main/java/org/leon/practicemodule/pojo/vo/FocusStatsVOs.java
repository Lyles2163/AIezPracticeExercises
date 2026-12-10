package org.leon.practicemodule.pojo.vo;

import java.util.List;

/** 个人中心「专注时长分布」统计视图对象与请求体。 */
public final class FocusStatsVOs {

    private FocusStatsVOs() {
    }

    public record CreateFocusSessionReq(
            String topic,
            Integer durationSeconds,
            /** 可选 yyyy-MM-dd，不传默认为当前时间 */
            String occurredDate
    ) {
    }

    public record FocusSliceVO(
            String topic,
            /** STUDY 专注学习 / DRILL 题库刷题 / OJ 编程题 / ASSIGNMENT 班级练习 */
            String sourceType,
            long durationSeconds,
            double percentage,
            int sessionCount
    ) {
    }

    public record FocusRecordVO(
            Long id,
            String topic,
            String sourceType,
            long durationSeconds,
            Long occurredAt,
            boolean deletable
    ) {
    }

    public record FocusDistributionVO(
            String rangeType,
            String startDate,
            String endDate,
            String rangeLabel,
            long totalDurationSeconds,
            int totalSessions,
            List<FocusSliceVO> slices,
            List<FocusRecordVO> records
    ) {
    }
}
