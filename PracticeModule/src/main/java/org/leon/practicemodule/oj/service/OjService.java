package org.leon.practicemodule.oj.service;

import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.oj.mapper.OjProblemMapper;
import org.leon.practicemodule.oj.mapper.OjSubmissionMapper;
import org.leon.practicemodule.oj.mapper.OjTestcaseMapper;
import org.leon.practicemodule.oj.mq.OjJudgePublisher;
import org.leon.practicemodule.oj.pojo.OjProblem;
import org.leon.practicemodule.oj.pojo.OjSubmission;
import org.leon.practicemodule.oj.pojo.OjSubmitReq;
import org.leon.practicemodule.oj.pojo.OjTestcase;
import org.leon.practicemodule.oj.pojo.vo.OjProblemItemVO;
import org.leon.practicemodule.oj.pojo.vo.OjProblemVO;
import org.leon.practicemodule.oj.pojo.vo.OjSubmissionVO;
import org.leon.practicemodule.oj.pojo.vo.OjSubmitVO;
import org.leon.practicemodule.oj.pojo.vo.OjTestcaseSampleVO;
import org.leon.practicemodule.oj.sandbox.JudgeLanguage;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.ShareConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * OJ（Online Judge）核心业务服务。
 * 支持内置公共编程题、审核通过的共享编程题与用户个人私有编程题（隔离他人未共享题）。
 */
@Service
public class OjService {

    private final OjProblemMapper problemMapper;
    private final OjTestcaseMapper testcaseMapper;
    private final OjSubmissionMapper submissionMapper;
    private final OjJudgePublisher publisher;
    private final int maxSourceBytes;
    private final Set<JudgeLanguage> allowedLanguages;
    private final ResourceShareMapper shareMapper;
    private final CommunityUserHelper userHelper;

    public OjService(OjProblemMapper problemMapper,
                     OjTestcaseMapper testcaseMapper,
                     OjSubmissionMapper submissionMapper,
                     OjJudgePublisher publisher,
                     int maxSourceBytes) {
        this(problemMapper, testcaseMapper, submissionMapper, publisher, maxSourceBytes, "python3", null, null);
    }

    public OjService(OjProblemMapper problemMapper,
                     OjTestcaseMapper testcaseMapper,
                     OjSubmissionMapper submissionMapper,
                     OjJudgePublisher publisher,
                     int maxSourceBytes,
                     String allowedLanguages) {
        this(problemMapper, testcaseMapper, submissionMapper, publisher, maxSourceBytes, allowedLanguages, null, null);
    }

    @Autowired
    public OjService(OjProblemMapper problemMapper,
                     OjTestcaseMapper testcaseMapper,
                     OjSubmissionMapper submissionMapper,
                     OjJudgePublisher publisher,
                     @Value("${oj.sandbox.max-source-bytes:65536}") int maxSourceBytes,
                     @Value("${oj.sandbox.allowed-languages:python3}") String allowedLanguages,
                     ResourceShareMapper shareMapper,
                     CommunityUserHelper userHelper) {
        this.problemMapper = problemMapper;
        this.testcaseMapper = testcaseMapper;
        this.submissionMapper = submissionMapper;
        this.publisher = publisher;
        this.maxSourceBytes = maxSourceBytes;
        this.allowedLanguages = JudgeLanguage.parseAllowed(allowedLanguages);
        this.shareMapper = shareMapper;
        this.userHelper = userHelper;
    }

    public OjSubmitVO submit(Long userId, OjSubmitReq req) {
        if (req == null || req.getProblemId() == null) {
            throw badRequest("请求参数不合法");
        }
        if (req.getSourceCode() == null || req.getSourceCode().isBlank()) {
            throw badRequest("代码不能为空");
        }
        if (req.getSourceCode().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > maxSourceBytes) {
            throw badRequest("代码长度超出限制");
        }

        JudgeLanguage language;
        try {
            language = JudgeLanguage.requireAllowed(req.getLanguage(), allowedLanguages);
        } catch (IllegalArgumentException e) {
            throw badRequest(e.getMessage());
        }

        OjProblem problem = problemMapper.selectById(req.getProblemId());
        if (problem == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "题目不存在");
        }
        requireVisibleProblem(userId, problem.getId());
        if (problem.getStatus() == null || problem.getStatus() != 1) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "题目已下架");
        }
        if (testcaseMapper.selectByProblemId(problem.getId()).isEmpty()) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "题目没有配置测试用例");
        }

        OjSubmission submission = new OjSubmission();
        submission.setUserId(userId);
        submission.setProblemId(problem.getId());
        submission.setLanguage(language.code());
        submission.setSourceCode(req.getSourceCode());
        submissionMapper.insert(submission);

        publisher.publish(submission.getId());
        return new OjSubmitVO(submission.getId());
    }

    public OjSubmissionVO getSubmission(Long userId, Long id) {
        OjSubmission submission = submissionMapper.selectById(id);
        if (submission == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "提交记录不存在");
        }
        if (!userId.equals(submission.getUserId())) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "无权查看该提交");
        }
        return OjSubmissionVO.from(submission);
    }

    public List<OjProblemItemVO> listProblems(long page, long pageSize) {
        return listProblems(null, "all", page, pageSize);
    }

    public List<OjProblemItemVO> listProblems(Long userId, String scopeRaw, long page, long pageSize) {
        long safePage = Math.max(page, 1);
        long safeSize = Math.min(Math.max(pageSize, 1), 100);
        String scope = normalizeScope(scopeRaw);
        if ("mine".equals(scope) && userId == null) {
            return List.of();
        }
        List<OjProblemMapper.ProblemListRow> rows = shareMapper == null
                ? problemMapper.selectEnabledPage((safePage - 1) * safeSize, safeSize)
                : problemMapper.selectVisibleEnabledPage(userId, scope, (safePage - 1) * safeSize, safeSize);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }

        Map<Long, QbResourceShare> shareMap = Collections.emptyMap();
        Map<Long, CommunityVOs.UserBriefVO> authors = Collections.emptyMap();
        if (shareMapper != null) {
            List<Long> ids = rows.stream().map(OjProblemMapper.ProblemListRow::id).toList();
            List<QbResourceShare> shares = shareMapper.selectByResources(ShareConstants.TYPE_OJ_PROBLEM, ids);
            if (shares != null && !shares.isEmpty()) {
                shareMap = new HashMap<>(shares.size());
                Set<Long> ownerIds = new LinkedHashSet<>();
                for (QbResourceShare r : shares) {
                    shareMap.put(r.getResourceId(), r);
                    if (r.getOwnerId() != null) ownerIds.add(r.getOwnerId());
                }
                if (userHelper != null && !ownerIds.isEmpty()) {
                    authors = userHelper.loadUserBriefs(ownerIds);
                }
            }
        }

        Map<Long, QbResourceShare> finalShares = shareMap;
        Map<Long, CommunityVOs.UserBriefVO> finalAuthors = authors;
        return rows.stream().map(r -> {
            QbResourceShare s = finalShares.get(r.id());
            if (s == null) {
                return new OjProblemItemVO(
                        r.id(), r.title(), r.difficulty(), r.timeLimitMs(), r.memoryLimitMb(),
                        r.submitCount(), r.acceptedCount(), r.acceptRate(),
                        null, null, false, false, null);
            }
            boolean ownedByMe = userId != null && userId.equals(s.getOwnerId());
            boolean approved = ShareConstants.STATUS_APPROVED.equals(s.getShareStatus());
            CommunityVOs.UserBriefVO author = finalAuthors.get(s.getOwnerId());
            String authorName = author == null ? ("学员#" + s.getOwnerId()) : author.displayName();
            return new OjProblemItemVO(
                    r.id(), r.title(), r.difficulty(), r.timeLimitMs(), r.memoryLimitMb(),
                    r.submitCount(), r.acceptedCount(), r.acceptRate(),
                    s.getOwnerId(),
                    ownedByMe ? null : authorName,
                    ownedByMe,
                    approved,
                    s.getShareStatus());
        }).toList();
    }

    public OjProblemVO getProblem(Long id) {
        return getProblem(null, id);
    }

    public OjProblemVO getProblem(Long userId, Long id) {
        OjProblem problem = problemMapper.selectById(id);
        if (problem == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "题目不存在");
        }
        QbResourceShare share = requireVisibleProblem(userId, problem.getId());
        if (problem.getStatus() == null || problem.getStatus() != 1) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "题目已下架");
        }
        List<OjTestcaseSampleVO> samples = testcaseMapper.selectSamples(id).stream()
                .map(OjService::toSample)
                .toList();
        long submitCount = submissionMapper.countByProblemId(id);
        long acceptedCount = submissionMapper.countAcceptedByProblemId(id);

        Long ownerId = share == null ? null : share.getOwnerId();
        boolean ownedByMe = share != null && userId != null && userId.equals(share.getOwnerId());
        boolean approved = share != null && ShareConstants.STATUS_APPROVED.equals(share.getShareStatus());
        String shareStatus = share == null ? null : share.getShareStatus();
        String authorName = null;
        if (share != null && !ownedByMe && userHelper != null) {
            CommunityVOs.UserBriefVO brief = userHelper.loadUserBrief(share.getOwnerId());
            authorName = brief == null ? null : brief.displayName();
        }

        return new OjProblemVO(problem.getId(), problem.getSubjectId(), problem.getTitle(),
                problem.getDescription(), sanitizeTemplateCode(problem.getTemplateCode()), problem.getDifficulty(),
                problem.getTimeLimitMs(), problem.getMemoryLimitMb(), maxSourceBytes,
                submitCount, acceptedCount, acceptanceRate(submitCount, acceptedCount), samples,
                ownerId, authorName, ownedByMe, approved, shareStatus);
    }

    public List<OjSubmissionVO> listMySubmissions(Long userId, Long problemId, int limit) {
        if (problemId == null || problemId <= 0) {
            throw badRequest("题目编号不合法");
        }
        int safeLimit = Math.min(Math.max(limit, 1), 50);
        return submissionMapper.selectRecentByUserAndProblem(userId, problemId, safeLimit).stream()
                .map(OjSubmissionVO::from)
                .toList();
    }

    /**
     * 校验用户是否有权查看/提交某道编程题：
     * - 无 qb_resource_share 记录 → 系统内置公共题，放行；
     * - share_status == APPROVED → 全站共享题，放行；
     * - owner_id == userId → 作者本人，放行（可在私有/待审期自测）；
     * - 管理员在待审复核期也可查看；
     * - 其他情况拒绝（403）。
     */
    private QbResourceShare requireVisibleProblem(Long userId, Long problemId) {
        if (shareMapper == null) {
            return null;
        }
        QbResourceShare share = shareMapper.selectByResource(ShareConstants.TYPE_OJ_PROBLEM, problemId);
        if (share == null) {
            return null;
        }
        if (ShareConstants.STATUS_APPROVED.equals(share.getShareStatus())) {
            return share;
        }
        if (userId != null && userId.equals(share.getOwnerId())) {
            return share;
        }
        if (userId != null && userHelper != null && userHelper.isSystemAdmin(userId)) {
            return share;
        }
        throw new PracticeException(PracticeErrorCode.FORBIDDEN, "该编程题尚未公开共享，无权访问");
    }

    static String sanitizeTemplateCode(String templateCode) {
        if (templateCode == null || templateCode.isBlank()) {
            return null;
        }
        String lower = templateCode.toLowerCase(Locale.ROOT);
        boolean looksLikeJava = lower.contains("public class ")
                || lower.contains("import java.")
                || lower.contains("system.out.");
        boolean looksLikeCpp = lower.contains("#include <iostream>")
                || lower.contains("#include <bits/stdc++.h>")
                || lower.contains("using namespace std")
                || lower.contains("std::cin")
                || lower.contains("std::cout");
        return (looksLikeJava || looksLikeCpp) ? null : templateCode;
    }

    private static String normalizeScope(String raw) {
        if (raw == null || raw.isBlank()) return "all";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if ("public".equals(lower) || "mine".equals(lower)) return lower;
        return "all";
    }

    private static OjTestcaseSampleVO toSample(OjTestcase testcase) {
        return new OjTestcaseSampleVO(testcase.getSeq(), testcase.getInputData(),
                testcase.getExpectedOutput());
    }

    private static double acceptanceRate(long submitCount, long acceptedCount) {
        if (submitCount <= 0) {
            return 0.0;
        }
        return Math.round(acceptedCount * 100.0 / submitCount) / 100.0;
    }

    private static PracticeException badRequest(String message) {
        return new PracticeException(PracticeErrorCode.BAD_REQUEST, message);
    }
}
