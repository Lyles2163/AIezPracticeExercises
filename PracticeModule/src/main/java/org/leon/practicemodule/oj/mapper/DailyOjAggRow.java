package org.leon.practicemodule.oj.mapper;

/** 按自然日聚合的 OJ 提交统计行（oj_submission） */
public record DailyOjAggRow(String day, int submitCount, int acceptedCount) {
}
