package org.leon.practicemodule.pojo;

import lombok.Data;

import java.util.List;

/** 批量删除题库请求体 */
@Data
public class BatchDeleteSubjectsReq {
    private List<Long> subjectIds;
    /** 是否确认级联清理题库下的题目、套卷与历史练习记录 */
    private boolean cascade = true;
}
