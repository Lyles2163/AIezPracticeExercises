package org.leon.practicemodule.oj.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.oj.mapper.OjProblemMapper;
import org.leon.practicemodule.oj.mapper.OjSubmissionMapper;
import org.leon.practicemodule.oj.mapper.OjTestcaseMapper;
import org.leon.practicemodule.oj.mq.OjJudgeConsumer;
import org.leon.practicemodule.oj.mq.OjJudgePublisher;
import org.leon.practicemodule.oj.pojo.OjProblem;
import org.leon.practicemodule.oj.pojo.OjSubmission;
import org.leon.practicemodule.oj.pojo.OjSubmitReq;
import org.leon.practicemodule.oj.pojo.OjTestcase;
import org.leon.practicemodule.oj.pojo.mq.OjJudgeEvent;
import org.leon.practicemodule.oj.sandbox.DockerSandbox;
import org.leon.practicemodule.oj.sandbox.JudgeLanguage;
import org.leon.practicemodule.oj.sandbox.OjCompileException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 提交入口的守门逻辑：参数/语言/题目状态任一不合法都必须 40000/40400/40900 且不投递消息。
 * 重点是"坏请求绝不能进队列"——进了队列就得等判题机发现，反馈延迟还浪费资源。
 */
class OjServiceTest {

    private final OjProblemMapper problemMapper = mock(OjProblemMapper.class);
    private final OjTestcaseMapper testcaseMapper = mock(OjTestcaseMapper.class);
    private final OjSubmissionMapper submissionMapper = mock(OjSubmissionMapper.class);
    private final OjJudgePublisher publisher = mock(OjJudgePublisher.class);
    private final OjService service =
            new OjService(problemMapper, testcaseMapper, submissionMapper, publisher, 100);

    @Test
    @DisplayName("代码为空 -> 40000，不落库不投递")
    void rejectsBlankCode() {
        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.submit(1L, req(1L, "python3", "  ")));

        assertEquals(PracticeErrorCode.BAD_REQUEST, ex.errorCode());
        // BaseMapper 的 insert 有 insert(T) 和 insert(Collection<T>) 两个重载，
        // 无类型实参的 any() 会被判为引用不明确，这里显式给类型
        verify(submissionMapper, never()).insert(org.mockito.ArgumentMatchers.<OjSubmission>any());
        verify(publisher, never()).publish(any());
    }

    @Test
    @DisplayName("默认仅 Python 演示：提交 C / Java / C++ / Rust -> 40000 报服务器内存吃紧，且不落库不入队")
    void rejectsNonPythonLanguagesWithMemoryTightMessage() {
        for (String lang : new String[]{"c", "C", "java", "cpp", "rust"}) {
            PracticeException ex = assertThrows(PracticeException.class,
                    () -> service.submit(1L, req(1L, lang, "int main(){return 0;}")));
            assertEquals(PracticeErrorCode.BAD_REQUEST, ex.errorCode());
            assertEquals(JudgeLanguage.PYTHON_ONLY_MESSAGE, ex.getMessage());
        }
        verify(submissionMapper, never()).insert(org.mockito.ArgumentMatchers.<OjSubmission>any());
        verify(publisher, never()).publish(any());
    }

    @Test
    @DisplayName("DockerSandbox 默认仅 Python：传入非 Python 语言直接拒绝，不启动容器")
    void dockerSandboxRejectsNonPythonWithoutStartingContainer() {
        DockerSandbox sandbox = new DockerSandbox(384, 30_000, 1_048_576);
        OjCompileException ex = assertThrows(OjCompileException.class,
                () -> sandbox.compile("int main(){return 0;}", JudgeLanguage.C));
        assertEquals(JudgeLanguage.PYTHON_ONLY_MESSAGE, ex.getMessage());
    }

    @Test
    @DisplayName("OjJudgeConsumer 收到非 Python 历史消息：直接落终态提示内存吃紧，不调判题沙箱")
    void consumerRejectsNonPythonWithoutInvokingJudger() {
        OjJudger judger = mock(OjJudger.class);
        OjJudgeConsumer consumer = new OjJudgeConsumer(submissionMapper, problemMapper, testcaseMapper, judger);

        OjSubmission submission = new OjSubmission();
        submission.setId(88L);
        submission.setProblemId(9L);
        submission.setLanguage("c");
        submission.setStatus("PENDING");
        when(submissionMapper.selectById(88L)).thenReturn(submission);

        OjProblem problem = new OjProblem();
        problem.setId(9L);
        when(problemMapper.selectById(9L)).thenReturn(problem);
        when(testcaseMapper.selectByProblemId(9L)).thenReturn(List.of(new OjTestcase(), new OjTestcase()));

        OjJudgeEvent event = new OjJudgeEvent();
        event.setSubmissionId(88L);
        consumer.onJudgeRequest(event);

        verify(submissionMapper).markFinished(88L, "CE", 0, 2, 0L, JudgeLanguage.PYTHON_ONLY_MESSAGE);
        verify(judger, never()).judge(any(), any(), any(), any());
    }

    @Test
    @DisplayName("题目已下架 -> 40900")
    void rejectsDisabledProblem() {
        OjProblem problem = new OjProblem();
        problem.setId(9L);
        problem.setStatus(0);
        when(problemMapper.selectById(9L)).thenReturn(problem);

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.submit(1L, req(9L, "python3", "print(1)")));

        assertEquals(PracticeErrorCode.CONFLICT, ex.errorCode());
    }

    @Test
    @DisplayName("题目没有用例 -> 40900")
    void rejectsProblemWithoutTestcases() {
        OjProblem problem = new OjProblem();
        problem.setId(9L);
        problem.setStatus(1);
        when(problemMapper.selectById(9L)).thenReturn(problem);
        when(testcaseMapper.selectByProblemId(9L)).thenReturn(List.of());

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.submit(1L, req(9L, "python3", "print(1)")));

        assertEquals(PracticeErrorCode.CONFLICT, ex.errorCode());
    }

    @Test
    @DisplayName("正常提交 Python -> 落库后立刻投递，返回 submissionId")
    void publishesAfterInsert() {
        OjProblem problem = new OjProblem();
        problem.setId(9L);
        problem.setStatus(1);
        when(problemMapper.selectById(9L)).thenReturn(problem);
        when(testcaseMapper.selectByProblemId(9L)).thenReturn(List.of(new OjTestcase()));
        OjSubmission insertArg = any(OjSubmission.class);
        when(submissionMapper.insert(insertArg)).thenAnswer(inv -> {
            inv.getArgument(0, OjSubmission.class).setId(42L);
            return 1;
        });

        var vo = service.submit(7L, req(9L, "python3", "print(1 + 2)"));

        assertEquals(42L, vo.submissionId());
        verify(publisher).publish(42L);
    }

    @Test
    @DisplayName("查看别人的提交 -> 40300")
    void rejectsForeignSubmission() {
        OjSubmission submission = new OjSubmission();
        submission.setId(5L);
        submission.setUserId(2L);
        when(submissionMapper.selectById(5L)).thenReturn(submission);

        PracticeException ex = assertThrows(PracticeException.class,
                () -> service.getSubmission(1L, 5L));

        assertEquals(PracticeErrorCode.FORBIDDEN, ex.errorCode());
    }

    @Test
    @DisplayName("题目详情带提交统计：通过率 = AC 次数 / 提交次数，两位小数")
    void problemDetailCarriesAcceptStats() {
        OjProblem problem = new OjProblem();
        problem.setId(9L);
        problem.setTitle("A+B");
        problem.setStatus(1);
        when(problemMapper.selectById(9L)).thenReturn(problem);
        when(testcaseMapper.selectSamples(9L)).thenReturn(List.of());
        when(submissionMapper.countByProblemId(9L)).thenReturn(8L);
        when(submissionMapper.countAcceptedByProblemId(9L)).thenReturn(3L);

        var vo = service.getProblem(9L);

        assertEquals(8L, vo.submitCount());
        assertEquals(3L, vo.acceptedCount());
        // 3 / 8 = 0.375 -> 0.38；与列表 SQL 的 ROUND(..., 2) 同口径
        assertEquals(0.38, vo.acceptRate());
        // 代码长度限制直接透出配置值，前端要靠它显示"代码长度限制"
        assertEquals(100, vo.maxSourceBytes());
    }

    @Test
    @DisplayName("没人提交过时通过率是 0 而不是 NaN")
    void acceptRateIsZeroWhenNoSubmission() {
        OjProblem problem = new OjProblem();
        problem.setId(9L);
        problem.setStatus(1);
        when(problemMapper.selectById(9L)).thenReturn(problem);
        when(testcaseMapper.selectSamples(9L)).thenReturn(List.of());

        var vo = service.getProblem(9L);

        assertEquals(0L, vo.submitCount());
        assertEquals(0.0, vo.acceptRate());
    }

    @Test
    @DisplayName("历史 Java/C++ 模板会被自动过滤，Python/C 模板保留")
    void sanitizesLegacyJavaAndCppTemplates() {
        assertEquals(null, OjService.sanitizeTemplateCode("import java.util.Scanner;\npublic class Main {}"));
        assertEquals(null, OjService.sanitizeTemplateCode("#include <iostream>\nusing namespace std;"));
        String py = "import sys\nprint(sum(map(int, sys.stdin.read().split())))";
        assertEquals(py, OjService.sanitizeTemplateCode(py));
        String c = "#include <stdio.h>\nint main(void) { return 0; }";
        assertEquals(c, OjService.sanitizeTemplateCode(c));
    }

    private static OjSubmitReq req(Long problemId, String language, String code) {
        OjSubmitReq req = new OjSubmitReq();
        req.setProblemId(problemId);
        req.setLanguage(language);
        req.setSourceCode(code);
        return req;
    }
}
