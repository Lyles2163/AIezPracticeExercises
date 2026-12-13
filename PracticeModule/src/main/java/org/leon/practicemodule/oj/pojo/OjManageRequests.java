package org.leon.practicemodule.oj.pojo;

import lombok.Data;

import java.util.List;

/** 个人编程题创建、编辑与批量导入请求体。 */
public final class OjManageRequests {

    private OjManageRequests() {
    }

    @Data
    public static class TestcaseInput {
        private String inputData;
        private String expectedOutput;
        private Boolean sample;
    }

    @Data
    public static class SaveOjProblemReq {
        private Long subjectId;
        private String title;
        private String description;
        private String templateCode;
        private Integer difficulty;
        private Integer timeLimitMs;
        private Integer memoryLimitMb;
        private Integer status;
        private List<TestcaseInput> testcases;
    }

    @Data
    public static class BatchCreateOjProblemsReq {
        private String sourceFileName;
        private List<SaveOjProblemReq> problems;
    }
}
