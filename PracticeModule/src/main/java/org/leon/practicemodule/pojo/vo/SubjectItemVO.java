package org.leon.practicemodule.pojo.vo;

import lombok.Data;

/** 科目卡片：题库入口页的一格 */
@Data
public class SubjectItemVO {
    private Long id;
    private String name;
    private String subjectKey;
    private String icon;
    private String description;
    /** 所属用户ID（1=公共题库，其他=个人题库） */
    private Long ownerId;
    /** 是否为当前用户自己的个人科目 */
    private boolean personal;
    /** 是否为审核通过的全站共享题库（含他人共享及本人已共享） */
    private boolean shared;
    /** 共享题库的作者展示名（系统内置公共题库为 null） */
    private String authorName;
    /** 共享状态：PRIVATE / PENDING / APPROVED / REJECTED（内置公共题库为 null） */
    private String shareStatus;
    /** 当前登录用户是否有权删除该题库（题库作者本人或系统管理员） */
    private boolean canDelete;
    private long questionCount;
    private long myTotal;
    private long myCorrect;
    /** 0~1，两位小数；未答题时 0 */
    private double myAccuracy;
    /** epoch 毫秒，未答题时 null */
    private Long lastAnswerAt;
}
