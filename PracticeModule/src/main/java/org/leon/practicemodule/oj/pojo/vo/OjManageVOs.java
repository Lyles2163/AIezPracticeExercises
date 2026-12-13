package org.leon.practicemodule.oj.pojo.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/** 个人编程题管理与导入响应 VO 集合。 */
public final class OjManageVOs {

    private OjManageVOs() {
    }

    @Data
    public static class MyOjTestcaseVO implements Serializable {
        private Long id;
        private Integer seq;
        private String inputData;
        private String expectedOutput;
        private boolean sample;
    }

    @Data
    public static class MyOjProblemItemVO implements Serializable {
        private Long id;
        private Long subjectId;
        private String title;
        private String descriptionBrief;
        private Integer difficulty;
        private Integer timeLimitMs;
        private Integer memoryLimitMb;
        private Integer status;
        private long testcaseCount;
        private long sampleCount;
        private long submitCount;
        private long acceptedCount;
        private String shareStatus;
        private String submitNote;
        private String reviewNote;
        private Long submittedAt;
        private Long reviewedAt;
        private Long createTime;
        private Long updateTime;
    }

    @Data
    public static class MyOjProblemDetailVO implements Serializable {
        private Long id;
        private Long subjectId;
        private String title;
        private String description;
        private String templateCode;
        private Integer difficulty;
        private Integer timeLimitMs;
        private Integer memoryLimitMb;
        private Integer status;
        private String shareStatus;
        private String submitNote;
        private String reviewNote;
        private Long submittedAt;
        private Long reviewedAt;
        private boolean shareReset;
        private List<MyOjTestcaseVO> testcases;
        private Long createTime;
        private Long updateTime;
    }

    @Data
    public static class OjImportResultVO implements Serializable {
        private String fileName;
        private String fileType;
        private int totalParsed;
        private int importedCount;
        private int skippedCount;
        private List<Long> problemIds;
        private List<String> warnings;
    }

    @Data
    public static class BatchOjCreateResultVO implements Serializable {
        private int totalRequested;
        private int savedCount;
        private int failedCount;
        private List<Long> problemIds;
        private List<String> errors;
    }
}
