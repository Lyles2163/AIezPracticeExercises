package org.leon.practicemodule.pojo.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单日刷题与学习时长热力图单元 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DailyActivityVO {
    private String date;
    private int count;
    private int questionCount;
    private int correctCount;
    private int ojCount;
    private long durationSeconds;
}
