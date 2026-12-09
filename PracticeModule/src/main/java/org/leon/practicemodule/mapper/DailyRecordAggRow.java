package org.leon.practicemodule.mapper;

/** 按自然日聚合的答题统计行（qb_user_answer_record） */
public record DailyRecordAggRow(String day, int totalCount, int correctCount,
                                long recordedDurationMs, int untimedCount) {
}
