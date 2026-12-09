package org.leon.practicemodule.pojo.vo;

import lombok.Data;

import java.util.List;

/** GET /practice/stats/activity 完整响应体 */
@Data
public class UserActivityVO {
    /** null 表示近一年（rolling 365 天）；具体数字表示自然年（01-01 ~ 12-31） */
    private Integer year;
    private String rangeStart;
    private String rangeEnd;
    private List<Integer> availableYears;
    private ActivitySummaryVO summary;
    private List<DailyActivityVO> daily;
}
