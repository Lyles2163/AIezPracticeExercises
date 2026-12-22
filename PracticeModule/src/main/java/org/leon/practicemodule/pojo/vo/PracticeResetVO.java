package org.leon.practicemodule.pojo.vo;

import lombok.Data;

/** 重置单科刷题进度响应体。 */
@Data
public class PracticeResetVO {
    private Long subjectId;
    private Long resetAfterRecordId;
    private Integer resetCount;
    private StatDeltaVO statDelta;
}
