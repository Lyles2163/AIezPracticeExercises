package org.leon.practicemodule.pojo.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 题库删除与清理管理页专用 VO 集合 */
public final class SubjectDeleteVOs {

    private SubjectDeleteVOs() {
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ManageableSubjectVO {
        private Long id;
        private String name;
        private String subjectKey;
        private String icon;
        private String description;
        private Long ownerId;
        private String ownerName;
        /** PUBLIC=内置公共题库 / SHARED=审核通过的社区共享题库 / PERSONAL=个人题库 */
        private String scope;
        private boolean personal;
        private boolean shared;
        private boolean canDelete;
        private String shareStatus;
        /** 1=启用 / 0=停用 */
        private int status;
        private long questionCount;
        private long enabledQuestionCount;
        private long paperCount;
        private Long createdAt;
        private Long updatedAt;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubjectDeleteResultVO {
        private Long subjectId;
        private String subjectName;
        private int deletedQuestions;
        private int deletedPapers;
        private int deletedBatches;
        private int deletedAnswerRecords;
        private int deletedWrongs;
        private int deletedFavorites;
        private int deletedAttempts;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BatchDeleteSubjectsResultVO {
        private int deletedCount;
        private List<Long> deletedSubjectIds;
        private int deletedQuestions;
        private int deletedPapers;
    }
}
