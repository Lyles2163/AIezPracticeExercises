package org.leon.aimodule.questionimport;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** AI 文件识别 → 个人题库 MCP 入库前后端契约 DTO。 */
public final class QuestionImportDtos {

    private QuestionImportDtos() {
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExtractedOption {
        private String optionKey;
        private String content;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExtractedQuestion {
        /** 1单选 2多选 3判断 4填空 5简答 */
        private Integer type;
        private String title;
        private List<ExtractedOption> options = new ArrayList<>();
        /** 严格匹配 PracticeModule QuestionPayloadValidator 规范的 JSON 字符串 */
        private String answerJson;
        private String analysis;
        /** 1简单 2中等 3困难 */
        private Integer difficulty;
        private List<String> tags = new ArrayList<>();
    }

    @Data
    public static class ExtractResponse {
        private String fileName;
        private String fileType;
        private int extractedChars;
        private boolean truncated;
        private String modelUsed;
        private String suggestedSubjectName;
        private List<ExtractedQuestion> questions = new ArrayList<>();
        private List<String> warnings = new ArrayList<>();
    }

    @Data
    public static class CommitRequest {
        private Long subjectId;
        private String newSubjectName;
        private String sourceFileName;
        /** 可选：追加写入的已有导入批次 ID；为空时新建批次 */
        private Long batchId;
        private List<ExtractedQuestion> questions = new ArrayList<>();
    }

    @Data
    public static class CommitResponse {
        /** "mcp" 或 "http-fallback" */
        private String via;
        private String mcpToolName;
        private Long batchId;
        private Long subjectId;
        private String subjectName;
        private int totalRequested;
        private int savedCount;
        private int failedCount;
        private List<Long> questionIds = new ArrayList<>();
        private List<String> errors = new ArrayList<>();
    }

    @Data
    public static class PersonalSubjectDto {
        private Long id;
        private String name;
        private String subjectKey;
        private String description;
        private long questionCount;
        private long paperCount;
    }

    @Data
    public static class SubjectsResponse {
        /** "mcp" 或 "http-fallback" */
        private String via;
        private String mcpToolName;
        private List<PersonalSubjectDto> subjects = new ArrayList<>();
    }

    @Data
    public static class ParsedFileTextResponse {
        private String fileName;
        private String fileType;
        private int extractedChars;
        private boolean truncated;
        private String text;
    }

    @Data
    public static class CreateJobResponse {
        private String jobId;
        private String fileName;
        private String fileType;
        private int originalChars;
        private boolean truncated;
        private int totalChunks;
        /** 0 表示全部提取（不限题数，受全局安全上限保护） */
        private int maxQuestions;
        private boolean autoCommit;
        private String modelUsed;
    }

    @Data
    public static class JobSnapshotResponse {
        private String jobId;
        /** RUNNING / COMPLETED / PARTIAL / CANCELLED / FAILED */
        private String status;
        private String fileName;
        private String fileType;
        private int originalChars;
        private boolean truncated;
        private String modelUsed;
        private String suggestedSubjectName;
        private boolean autoCommit;
        private int maxQuestions;
        private int totalChunks;
        private int completedChunks;
        private int failedChunks;
        private int extractedCount;
        private int dedupedCount;
        private int savedCount;
        private Long subjectId;
        private String subjectName;
        private Long batchId;
        private String via;
        private String mcpToolName;
        private List<ExtractedQuestion> questions = new ArrayList<>();
        private List<String> warnings = new ArrayList<>();
        private String errorMessage;
    }

    @Data
    public static class CancelJobResponse {
        private String jobId;
        private String status;
        private int completedChunks;
        private int totalChunks;
        private int extractedCount;
        private int savedCount;
        private Long subjectId;
        private String subjectName;
        private Long batchId;
    }

    // ==================== AI 编程题提取与 MCP 落库 ====================

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExtractedOjTestcase {
        private String inputData;
        private String expectedOutput;
        private boolean sample;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExtractedOjProblem {
        private String title;
        private String description;
        private String templateCode;
        /** 1简单 2中等 3困难 */
        private Integer difficulty;
        private Integer timeLimitMs;
        private Integer memoryLimitMb;
        private List<ExtractedOjTestcase> testcases = new ArrayList<>();
    }

    @Data
    public static class ExtractOjResponse {
        private String fileName;
        private String fileType;
        private int extractedChars;
        private boolean truncated;
        private String modelUsed;
        private List<ExtractedOjProblem> problems = new ArrayList<>();
        private List<String> warnings = new ArrayList<>();
    }

    @Data
    public static class CommitOjRequest {
        private String sourceFileName;
        private List<ExtractedOjProblem> problems = new ArrayList<>();
    }

    @Data
    public static class CommitOjResponse {
        /** "mcp" 或 "http-fallback" */
        private String via;
        private String mcpToolName;
        private int totalRequested;
        private int savedCount;
        private int failedCount;
        private List<Long> problemIds = new ArrayList<>();
        private List<String> errors = new ArrayList<>();
    }
}
