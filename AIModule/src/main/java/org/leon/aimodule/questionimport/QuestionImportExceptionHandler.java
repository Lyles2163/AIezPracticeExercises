package org.leon.aimodule.questionimport;

import lombok.extern.slf4j.Slf4j;
import org.leon.commonjwt.pojo.Result;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 仅覆盖 questionimport 包的异常处理器，保持与仓库既有 HTTP 200 + Result(code=0) 契约一致。
 */
@Slf4j
@RestControllerAdvice(basePackages = "org.leon.aimodule.questionimport")
public class QuestionImportExceptionHandler {

    @ExceptionHandler(QuestionImportException.class)
    public Result<Void> handleBiz(QuestionImportException e) {
        return Result.error(e.getMessage());
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public Result<Void> handleMissingHeader(MissingRequestHeaderException e) {
        return Result.error("缺少身份请求头：" + e.getHeaderName());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Void> handleMaxSize(MaxUploadSizeExceededException e) {
        return Result.error("上传文件超过大小上限（最大 10MB）");
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> handleUnexpected(Exception e) {
        log.error("[question-import] 未预期异常", e);
        return Result.error("AI 智能导题服务暂时不可用，请稍后重试");
    }
}
