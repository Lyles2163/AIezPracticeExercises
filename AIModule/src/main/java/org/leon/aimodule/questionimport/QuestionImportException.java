package org.leon.aimodule.questionimport;

/** AI 智能导题流程中的业务拒绝异常（统一返回 HTTP 200 + Result.error）。 */
public class QuestionImportException extends RuntimeException {

    public QuestionImportException(String message) {
        super(message);
    }

    public QuestionImportException(String message, Throwable cause) {
        super(message, cause);
    }
}
