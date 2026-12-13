package org.leon.practicemodule.oj.service;

import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.oj.mapper.OjProblemMapper;
import org.leon.practicemodule.oj.mapper.OjTestcaseMapper;
import org.leon.practicemodule.oj.parse.OjDocumentParser;
import org.leon.practicemodule.oj.parse.OjProblemValidator;
import org.leon.practicemodule.oj.parse.OjTemplateGenerator;
import org.leon.practicemodule.oj.pojo.OjManageRequests;
import org.leon.practicemodule.oj.pojo.OjProblem;
import org.leon.practicemodule.oj.pojo.OjTestcase;
import org.leon.practicemodule.oj.pojo.vo.OjManageVOs;
import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.service.PracticePages;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.ShareConstants;
import org.leon.practicemodule.share.service.ShareReviewService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 个人编程题导入与管理服务：
 * - 手动 CRUD（含完整示例/隐藏测试用例维护）
 * - .json / .md 模板批量解析落库
 * - AI 批量落库入口（供 MCP / 内部 HTTP 通道调用）
 * - 编辑已提交/已共享编程题时自动重置为 PRIVATE 并记录审核日志
 */
@Service
public class OjManageService {

    public static final int MAX_BATCH_CREATE = 30;

    private final OjProblemMapper problemMapper;
    private final OjTestcaseMapper testcaseMapper;
    private final ResourceShareMapper shareMapper;
    private final ShareReviewService shareReviewService;
    private final OjProblemValidator validator;
    private final OjDocumentParser documentParser;
    private final OjTemplateGenerator templateGenerator;

    public OjManageService(OjProblemMapper problemMapper,
                           OjTestcaseMapper testcaseMapper,
                           ResourceShareMapper shareMapper,
                           ShareReviewService shareReviewService,
                           OjProblemValidator validator,
                           OjDocumentParser documentParser,
                           OjTemplateGenerator templateGenerator) {
        this.problemMapper = problemMapper;
        this.testcaseMapper = testcaseMapper;
        this.shareMapper = shareMapper;
        this.shareReviewService = shareReviewService;
        this.validator = validator;
        this.documentParser = documentParser;
        this.templateGenerator = templateGenerator;
    }

    public PageVO<OjManageVOs.MyOjProblemItemVO> pageMyProblems(Long userId,
                                                                Integer difficulty,
                                                                Integer status,
                                                                String shareStatusRaw,
                                                                String keywordRaw,
                                                                Long pageNum,
                                                                Long pageSize) {
        requireUser(userId);
        PracticePages.PageParam param = PracticePages.of(pageNum, pageSize);
        String shareStatus = ShareConstants.normalizeStatusFilter(shareStatusRaw);
        String keyword = keywordRaw == null ? null : keywordRaw.trim();
        if (keyword != null && keyword.isEmpty()) keyword = null;

        long total = problemMapper.countMyProblems(userId, difficulty, status, shareStatus, keyword);
        if (total == 0 || param.offset() >= total) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }
        List<OjProblem> rows = problemMapper.selectMyProblemsPage(
                userId, difficulty, status, shareStatus, keyword, param.offset(), param.pageSize());
        if (rows == null || rows.isEmpty()) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }

        List<Long> ids = rows.stream().map(OjProblem::getId).toList();
        Map<Long, QbResourceShare> shareMap = shareReviewService.loadShareMap(ShareConstants.TYPE_OJ_PROBLEM, ids);
        Map<Long, OjTestcaseMapper.TestcaseCountRow> tcMap = new HashMap<>();
        List<OjTestcaseMapper.TestcaseCountRow> tcRows = testcaseMapper.countByProblemIds(ids);
        if (tcRows != null) {
            for (OjTestcaseMapper.TestcaseCountRow r : tcRows) tcMap.put(r.problemId(), r);
        }
        Map<Long, OjProblemMapper.ProblemSubmitAggRow> subMap = new HashMap<>();
        List<OjProblemMapper.ProblemSubmitAggRow> subRows = problemMapper.aggSubmissionsByProblemIds(ids);
        if (subRows != null) {
            for (OjProblemMapper.ProblemSubmitAggRow r : subRows) subMap.put(r.problemId(), r);
        }

        List<OjManageVOs.MyOjProblemItemVO> out = new ArrayList<>(rows.size());
        for (OjProblem p : rows) {
            QbResourceShare s = shareMap.get(p.getId());
            OjTestcaseMapper.TestcaseCountRow tc = tcMap.get(p.getId());
            OjProblemMapper.ProblemSubmitAggRow sub = subMap.get(p.getId());

            OjManageVOs.MyOjProblemItemVO vo = new OjManageVOs.MyOjProblemItemVO();
            vo.setId(p.getId());
            vo.setSubjectId(p.getSubjectId() == null ? 0L : p.getSubjectId());
            vo.setTitle(p.getTitle());
            vo.setDescriptionBrief(briefOf(p.getDescription()));
            vo.setDifficulty(p.getDifficulty() == null ? 1 : p.getDifficulty());
            vo.setTimeLimitMs(p.getTimeLimitMs() == null ? OjProblemValidator.DEFAULT_TIME_MS : p.getTimeLimitMs());
            vo.setMemoryLimitMb(p.getMemoryLimitMb() == null ? OjProblemValidator.DEFAULT_MEMORY_MB : p.getMemoryLimitMb());
            vo.setStatus(p.getStatus() == null ? 1 : p.getStatus());
            vo.setTestcaseCount(tc == null ? 0L : tc.totalCount());
            vo.setSampleCount(tc == null ? 0L : tc.sampleCount());
            vo.setSubmitCount(sub == null ? 0L : sub.submitCount());
            vo.setAcceptedCount(sub == null ? 0L : sub.acceptedCount());
            vo.setShareStatus(s == null ? ShareConstants.STATUS_PRIVATE : s.getShareStatus());
            vo.setSubmitNote(s == null ? null : s.getSubmitNote());
            vo.setReviewNote(s == null ? null : s.getReviewNote());
            vo.setSubmittedAt(s == null || s.getSubmittedAt() == null ? null : s.getSubmittedAt().getTime());
            vo.setReviewedAt(s == null || s.getReviewedAt() == null ? null : s.getReviewedAt().getTime());
            vo.setCreateTime(p.getCreateTime() == null ? null : p.getCreateTime().getTime());
            vo.setUpdateTime(p.getUpdateTime() == null ? null : p.getUpdateTime().getTime());
            out.add(vo);
        }
        return PageVO.of(out, total, param.pageNum(), param.pageSize());
    }

    public OjManageVOs.MyOjProblemDetailVO getMyProblemDetail(Long userId, Long problemId) {
        requireUser(userId);
        OwnedOj owned = requireOwnedProblem(userId, problemId);
        List<OjTestcase> cases = testcaseMapper.selectByProblemId(problemId);
        return toDetailVo(owned.problem(), owned.share(), cases, false);
    }

    @Transactional
    public OjManageVOs.MyOjProblemDetailVO createProblem(Long userId, OjManageRequests.SaveOjProblemReq req) {
        requireUser(userId);
        OjProblemValidator.NormalizedProblem norm = validator.validateAndNormalize(req);

        OjProblem problem = new OjProblem();
        problem.setSubjectId(norm.subjectId());
        problem.setTitle(norm.title());
        problem.setDescription(norm.description());
        problem.setTemplateCode(norm.templateCode());
        problem.setDifficulty(norm.difficulty());
        problem.setTimeLimitMs(norm.timeLimitMs());
        problem.setMemoryLimitMb(norm.memoryLimitMb());
        problem.setStatus(norm.status());
        problemMapper.insert(problem);

        List<OjTestcase> savedCases = saveTestcases(problem.getId(), norm.testcases());
        QbResourceShare share = shareReviewService.initPrivateShare(
                ShareConstants.TYPE_OJ_PROBLEM, problem.getId(), userId);
        return toDetailVo(problem, share, savedCases, false);
    }

    @Transactional
    public OjManageVOs.MyOjProblemDetailVO updateProblem(Long userId, Long problemId, OjManageRequests.SaveOjProblemReq req) {
        requireUser(userId);
        OwnedOj owned = requireOwnedProblem(userId, problemId);
        OjProblemValidator.NormalizedProblem norm = validator.validateAndNormalize(req);

        OjProblem problem = owned.problem();
        problem.setSubjectId(norm.subjectId());
        problem.setTitle(norm.title());
        problem.setDescription(norm.description());
        problem.setTemplateCode(norm.templateCode());
        problem.setDifficulty(norm.difficulty());
        problem.setTimeLimitMs(norm.timeLimitMs());
        problem.setMemoryLimitMb(norm.memoryLimitMb());
        problem.setStatus(norm.status());
        problemMapper.updateById(problem);

        testcaseMapper.deleteByProblemId(problemId);
        List<OjTestcase> savedCases = saveTestcases(problemId, norm.testcases());

        boolean reset = shareReviewService.resetToPrivateOnEdit(
                ShareConstants.TYPE_OJ_PROBLEM, problemId, userId, "修改编程题题面、配置或测试用例");
        QbResourceShare latestShare = shareMapper.selectByResource(ShareConstants.TYPE_OJ_PROBLEM, problemId);
        return toDetailVo(problem, latestShare, savedCases, reset);
    }

    @Transactional
    public void deleteProblem(Long userId, Long problemId) {
        requireUser(userId);
        requireOwnedProblem(userId, problemId);
        testcaseMapper.deleteByProblemId(problemId);
        problemMapper.deleteById(problemId);
        shareReviewService.cleanupDeletedResource(ShareConstants.TYPE_OJ_PROBLEM, problemId);
    }

    public OjTemplateGenerator.TemplateFile generateTemplate(String format) {
        return templateGenerator.generate(format);
    }

    @Transactional
    public OjManageVOs.OjImportResultVO importFromFile(Long userId, byte[] bytes, String originalFileName) {
        requireUser(userId);
        String safeFileName = (originalFileName == null || originalFileName.isBlank())
                ? "oj-import.json"
                : originalFileName.trim();
        OjDocumentParser.ParsedOjBatch parsed = documentParser.parse(bytes, safeFileName);
        List<String> warnings = new ArrayList<>(parsed.warnings());
        List<Long> createdIds = new ArrayList<>();

        for (int i = 0; i < parsed.problems().size(); i++) {
            OjManageRequests.SaveOjProblemReq item = parsed.problems().get(i);
            try {
                OjManageVOs.MyOjProblemDetailVO created = createProblem(userId, item);
                createdIds.add(created.getId());
            } catch (PracticeException e) {
                String label = item.getTitle() == null || item.getTitle().isBlank()
                        ? ("第 " + (i + 1) + " 题")
                        : ("《" + item.getTitle().trim() + "》");
                warnings.add(label + "：" + e.getMessage());
            }
        }

        if (createdIds.isEmpty()) {
            String detail = warnings.isEmpty()
                    ? "未解析出可保存的合法编程题，请下载模板核对格式"
                    : String.join("；", warnings.stream().limit(3).toList());
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "编程题导入失败：" + detail);
        }

        OjManageVOs.OjImportResultVO vo = new OjManageVOs.OjImportResultVO();
        vo.setFileName(safeFileName);
        vo.setFileType(parsed.fileType());
        vo.setTotalParsed(parsed.totalBlocks());
        vo.setImportedCount(createdIds.size());
        vo.setSkippedCount(Math.max(0, parsed.problems().size() - createdIds.size()));
        vo.setProblemIds(createdIds);
        vo.setWarnings(warnings);
        return vo;
    }

    @Transactional
    public OjManageVOs.BatchOjCreateResultVO batchCreateProblems(Long userId,
                                                                 OjManageRequests.BatchCreateOjProblemsReq req) {
        requireUser(userId);
        if (req == null || req.getProblems() == null || req.getProblems().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "编程题列表不能为空");
        }
        if (req.getProblems().size() > MAX_BATCH_CREATE) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST,
                    "单次批量导入最多支持 " + MAX_BATCH_CREATE + " 道编程题");
        }

        List<Long> savedIds = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < req.getProblems().size(); i++) {
            OjManageRequests.SaveOjProblemReq item = req.getProblems().get(i);
            if (item == null) {
                errors.add("第 " + (i + 1) + " 题为空，已跳过");
                continue;
            }
            try {
                OjManageVOs.MyOjProblemDetailVO created = createProblem(userId, item);
                savedIds.add(created.getId());
            } catch (PracticeException e) {
                errors.add("第 " + (i + 1) + " 题：" + e.getMessage());
            }
        }

        if (savedIds.isEmpty()) {
            String detail = errors.isEmpty()
                    ? "没有合法的编程题可写入"
                    : String.join("；", errors.stream().limit(3).toList());
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "批量写入编程题失败：" + detail);
        }

        OjManageVOs.BatchOjCreateResultVO vo = new OjManageVOs.BatchOjCreateResultVO();
        vo.setTotalRequested(req.getProblems().size());
        vo.setSavedCount(savedIds.size());
        vo.setFailedCount(errors.size());
        vo.setProblemIds(savedIds);
        vo.setErrors(errors);
        return vo;
    }

    // ==================== 内部方法 ====================

    private record OwnedOj(OjProblem problem, QbResourceShare share) {
    }

    private OwnedOj requireOwnedProblem(Long userId, Long problemId) {
        if (problemId == null || problemId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "编程题 ID 不合法");
        }
        OjProblem problem = problemMapper.selectById(problemId);
        if (problem == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "编程题不存在");
        }
        QbResourceShare share = shareMapper.selectByResource(ShareConstants.TYPE_OJ_PROBLEM, problemId);
        if (share == null || !userId.equals(share.getOwnerId())) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "只能管理自己导入的个人编程题");
        }
        return new OwnedOj(problem, share);
    }

    private List<OjTestcase> saveTestcases(Long problemId, List<OjProblemValidator.NormalizedTestcase> cases) {
        List<OjTestcase> saved = new ArrayList<>(cases.size());
        for (OjProblemValidator.NormalizedTestcase tc : cases) {
            OjTestcase entity = new OjTestcase();
            entity.setProblemId(problemId);
            entity.setSeq(tc.seq());
            entity.setInputData(tc.inputData());
            entity.setExpectedOutput(tc.expectedOutput());
            entity.setIsSample(tc.sample() ? 1 : 0);
            testcaseMapper.insert(entity);
            saved.add(entity);
        }
        return saved;
    }

    private static OjManageVOs.MyOjProblemDetailVO toDetailVo(OjProblem p,
                                                              QbResourceShare s,
                                                              List<OjTestcase> cases,
                                                              boolean shareReset) {
        OjManageVOs.MyOjProblemDetailVO vo = new OjManageVOs.MyOjProblemDetailVO();
        vo.setId(p.getId());
        vo.setSubjectId(p.getSubjectId() == null ? 0L : p.getSubjectId());
        vo.setTitle(p.getTitle());
        vo.setDescription(p.getDescription() == null ? "" : p.getDescription());
        vo.setTemplateCode(p.getTemplateCode());
        vo.setDifficulty(p.getDifficulty() == null ? 1 : p.getDifficulty());
        vo.setTimeLimitMs(p.getTimeLimitMs() == null ? OjProblemValidator.DEFAULT_TIME_MS : p.getTimeLimitMs());
        vo.setMemoryLimitMb(p.getMemoryLimitMb() == null ? OjProblemValidator.DEFAULT_MEMORY_MB : p.getMemoryLimitMb());
        vo.setStatus(p.getStatus() == null ? 1 : p.getStatus());
        vo.setShareStatus(s == null ? ShareConstants.STATUS_PRIVATE : s.getShareStatus());
        vo.setSubmitNote(s == null ? null : s.getSubmitNote());
        vo.setReviewNote(s == null ? null : s.getReviewNote());
        vo.setSubmittedAt(s == null || s.getSubmittedAt() == null ? null : s.getSubmittedAt().getTime());
        vo.setReviewedAt(s == null || s.getReviewedAt() == null ? null : s.getReviewedAt().getTime());
        vo.setShareReset(shareReset);
        List<OjManageVOs.MyOjTestcaseVO> tcVos = new ArrayList<>();
        if (cases != null) {
            for (OjTestcase c : cases) {
                OjManageVOs.MyOjTestcaseVO item = new OjManageVOs.MyOjTestcaseVO();
                item.setId(c.getId());
                item.setSeq(c.getSeq());
                item.setInputData(c.getInputData() == null ? "" : c.getInputData());
                item.setExpectedOutput(c.getExpectedOutput() == null ? "" : c.getExpectedOutput());
                item.setSample(c.getIsSample() != null && c.getIsSample() == 1);
                tcVos.add(item);
            }
        }
        vo.setTestcases(tcVos);
        vo.setCreateTime(p.getCreateTime() == null ? null : p.getCreateTime().getTime());
        vo.setUpdateTime(p.getUpdateTime() == null ? null : p.getUpdateTime().getTime());
        return vo;
    }

    private static String briefOf(String description) {
        if (description == null || description.isBlank()) return "";
        String flat = description.replaceAll("\\s+", " ").trim();
        return flat.length() <= 140 ? flat : flat.substring(0, 140) + "…";
    }

    private static void requireUser(Long userId) {
        if (userId == null) {
            throw new PracticeException(PracticeErrorCode.IDENTITY_MISSING, "请先登录后再操作");
        }
    }
}
