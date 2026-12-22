package org.leon.practicemodule.pojo;

import lombok.Data;

/** 重置单科刷题进度请求体。 */
@Data
public class PracticeResetReq {
    private Long subjectId;
}
