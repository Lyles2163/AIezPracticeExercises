package org.leon.practicemodule.share.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.leon.practicemodule.cache.CacheInvalidator;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.QbQuestionMapper;
import org.leon.practicemodule.mapper.QbQuestionOptionMapper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.StatCountRow;
import org.leon.practicemodule.oj.mapper.OjProblemMapper;
import org.leon.practicemodule.oj.mapper.OjTestcaseMapper;
import org.leon.practicemodule.oj.pojo.OjProblem;
import org.leon.practicemodule.oj.pojo.OjTestcase;
import org.leon.practicemodule.pojo.QbQuestion;
import org.leon.practicemodule.pojo.QbQuestionOption;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.service.PracticePages;
import org.leon.practicemodule.service.SubjectGuards;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.mapper.ShareReviewLogMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.QbShareReviewLog;
import org.leon.practicemodule.share.pojo.ShareConstants;
import org.leon.practicemodule.share.pojo.vo.ShareVOs;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 普通个人题库（SUBJECT）与个人编程题（OJ_PROBLEM）统一的共享状态机与管理员审核服务。
 */
@Service
public class ShareReviewService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Map<Integer, String> TYPE_NAMES = Map.of(
            1, "单选题",
            2, "多选题",
            3, "判断题",
            4, "填空题",
            5, "简答题"
    );

    private final ResourceShareMapper shareMapper;
    private final ShareReviewLogMapper logMapper;
    private final QbSubjectMapper subjectMapper;
    private final QbQuestionMapper questionMapper;
    private final QbQuestionOptionMapper optionMapper;
    private final OjProblemMapper ojProblemMapper;
    private final OjTestcaseMapper ojTestcaseMapper;
    private final CommunityUserHelper userHelper;
    private CacheInvalidator cacheInvalidator;

    @Autowired(required = false)
    public void setCacheInvalidator(CacheInvalidator cacheInvalidator) {
        this.cacheInvalidator = cacheInvalidator;
    }

    /** 共享状态直接决定科目可见性与题目列表，状态机每次落地都要把这类缓存打掉 */
    private void invalidateVisibility(String type, Long resourceId) {
        if (cacheInvalidator != null && ShareConstants.TYPE_SUBJECT.equals(type)) {
            cacheInvalidator.onSubjectChanged(resourceId);
        }
    }

    public ShareReviewService(ResourceShareMapper shareMapper,
                              ShareReviewLogMapper logMapper,
                              QbSubjectMapper subjectMapper,
                              QbQuestionMapper questionMapper,
                              QbQuestionOptionMapper optionMapper,
                              OjProblemMapper ojProblemMapper,
                              OjTestcaseMapper ojTestcaseMapper,
                              CommunityUserHelper userHelper) {
        this.shareMapper = shareMapper;
        this.logMapper = logMapper;
        this.subjectMapper = subjectMapper;
        this.questionMapper = questionMapper;
        this.optionMapper = optionMapper;
        this.ojProblemMapper = ojProblemMapper;
        this.ojTestcaseMapper = ojTestcaseMapper;
        this.userHelper = userHelper;
    }

    // ==================== 内部协同（建题 / 编辑重置 / 删除清理 / 批量查询） ====================

    /** 新建/导入编程题落库时同步写入 PRIVATE 归属记录。 */
    @Transactional
    public QbResourceShare initPrivateShare(String resourceType, Long resourceId, Long ownerId) {
        QbResourceShare existing = shareMapper.selectByResource(resourceType, resourceId);
        if (existing != null) {
            return existing;
        }
        QbResourceShare share = new QbResourceShare();
        share.setResourceType(resourceType);
        share.setResourceId(resourceId);
        share.setOwnerId(ownerId);
        share.setShareStatus(ShareConstants.STATUS_PRIVATE);
        shareMapper.insert(share);
        return share;
    }

    /**
     * 作者修改资源内容（含编辑编程题、修改个人科目属性或增删改/导入该科目下题目）时调用：
     * 若原处于 PENDING 或 APPROVED，则自动重置为 PRIVATE 并记录审计日志。
     *
     * @return true 表示发生过共享状态自动重置（可用于向前端展示提示）
     */
    @Transactional
    public boolean resetToPrivateOnEdit(String resourceType, Long resourceId, Long operatorId, String reason) {
        if (resourceId == null) return false;
        QbResourceShare share = shareMapper.selectByResource(resourceType, resourceId);
        if (share == null) return false;
        String prev = share.getShareStatus();
        if (!ShareConstants.STATUS_PENDING.equals(prev) && !ShareConstants.STATUS_APPROVED.equals(prev)) {
            return false;
        }
        share.setShareStatus(ShareConstants.STATUS_PRIVATE);
        share.setReviewNote(null);
        share.setReviewerId(null);
        share.setReviewedAt(null);
        shareMapper.updateById(share);
        invalidateVisibility(resourceType, resourceId);
        appendLog(resourceType, resourceId, operatorId, ShareConstants.ACTION_AUTO_RESET_ON_EDIT,
                prev, ShareConstants.STATUS_PRIVATE, trimTo(reason, 500));
        return true;
    }

    @Transactional
    public void cleanupDeletedResource(String resourceType, Long resourceId) {
        if (resourceId == null) return;
        shareMapper.deleteByResource(resourceType, resourceId);
        logMapper.deleteByResource(resourceType, resourceId);
    }

    public Map<Long, QbResourceShare> loadShareMap(String resourceType, Collection<Long> resourceIds) {
        if (resourceIds == null || resourceIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<QbResourceShare> rows = shareMapper.selectByResources(resourceType, resourceIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, QbResourceShare> map = new HashMap<>(rows.size());
        for (QbResourceShare row : rows) {
            map.put(row.getResourceId(), row);
        }
        return map;
    }

    public boolean isApproved(String resourceType, Long resourceId) {
        return resourceId != null && shareMapper.countApproved(resourceType, resourceId) > 0;
    }

    // ==================== 作者侧：申请共享 / 撤回 / 查日志 ====================

    @Transactional
    public ShareVOs.ShareStatusVO submitShare(Long userId, String rawType, Long resourceId, String note) {
        String type = requireResourceType(rawType);
        if (resourceId == null || resourceId <= 0) {
            throw badRequest("资源 ID 不合法");
        }
        validateSubmitPreconditions(userId, type, resourceId);

        QbResourceShare share = shareMapper.selectByResource(type, resourceId);
        String prevStatus = share == null ? ShareConstants.STATUS_PRIVATE : share.getShareStatus();
        if (ShareConstants.STATUS_PENDING.equals(prevStatus)) {
            throw conflict("已提交共享申请，请等待管理员审核");
        }
        if (ShareConstants.STATUS_APPROVED.equals(prevStatus)) {
            throw conflict("该内容已通过审核并处于全站共享状态");
        }

        Date now = new Date();
        String cleanNote = trimTo(note, 300);
        if (share == null) {
            share = new QbResourceShare();
            share.setResourceType(type);
            share.setResourceId(resourceId);
            share.setOwnerId(userId);
            share.setShareStatus(ShareConstants.STATUS_PENDING);
            share.setSubmitNote(cleanNote);
            share.setSubmittedAt(now);
            shareMapper.insert(share);
        } else {
            share.setShareStatus(ShareConstants.STATUS_PENDING);
            share.setSubmitNote(cleanNote);
            share.setSubmittedAt(now);
            share.setReviewerId(null);
            share.setReviewNote(null);
            share.setReviewedAt(null);
            shareMapper.updateById(share);
        }

        invalidateVisibility(type, resourceId);
        appendLog(type, resourceId, userId, ShareConstants.ACTION_SUBMIT,
                prevStatus, ShareConstants.STATUS_PENDING, cleanNote);
        return toStatusVo(share);
    }

    @Transactional
    public ShareVOs.ShareStatusVO withdrawShare(Long userId, String rawType, Long resourceId) {
        String type = requireResourceType(rawType);
        if (resourceId == null || resourceId <= 0) {
            throw badRequest("资源 ID 不合法");
        }
        requireOwnedResource(userId, type, resourceId);
        QbResourceShare share = shareMapper.selectByResource(type, resourceId);
        if (share == null || (!ShareConstants.STATUS_PENDING.equals(share.getShareStatus())
                && !ShareConstants.STATUS_APPROVED.equals(share.getShareStatus()))) {
            throw conflict("仅待审核或已共享的内容支持撤回");
        }
        String prev = share.getShareStatus();
        share.setShareStatus(ShareConstants.STATUS_PRIVATE);
        share.setReviewNote(null);
        share.setReviewerId(null);
        share.setReviewedAt(null);
        shareMapper.updateById(share);

        String msg = ShareConstants.STATUS_APPROVED.equals(prev) ? "作者主动取消全站共享" : "作者撤回共享申请";
        invalidateVisibility(type, resourceId);
        appendLog(type, resourceId, userId, ShareConstants.ACTION_WITHDRAW,
                prev, ShareConstants.STATUS_PRIVATE, msg);
        return toStatusVo(share);
    }

    public List<ShareVOs.ShareReviewLogVO> listLogs(Long userId, String rawType, Long resourceId) {
        String type = requireResourceType(rawType);
        if (resourceId == null || resourceId <= 0) {
            throw badRequest("资源 ID 不合法");
        }
        boolean admin = userHelper.isSystemAdmin(userId);
        if (!admin) {
            requireOwnedResource(userId, type, resourceId);
        }
        return loadRecentLogs(type, resourceId, 30);
    }

    // ==================== 管理员审核中心 ====================

    public ShareVOs.ShareReviewSummaryVO getAdminSummary(Long adminUserId) {
        requireAdmin(adminUserId);
        long pendingSubjects = shareMapper.countByStatusAndType(ShareConstants.STATUS_PENDING, ShareConstants.TYPE_SUBJECT);
        long pendingOj = shareMapper.countByStatusAndType(ShareConstants.STATUS_PENDING, ShareConstants.TYPE_OJ_PROBLEM);
        long approved = shareMapper.countByStatus(ShareConstants.STATUS_APPROVED);
        long rejected = shareMapper.countByStatus(ShareConstants.STATUS_REJECTED);
        return new ShareVOs.ShareReviewSummaryVO(
                pendingSubjects + pendingOj,
                pendingSubjects,
                pendingOj,
                approved,
                rejected
        );
    }

    public PageVO<ShareVOs.ShareRequestItemVO> pageAdminRequests(Long adminUserId,
                                                                 String statusRaw,
                                                                 String typeRaw,
                                                                 String keywordRaw,
                                                                 Long pageNumRaw,
                                                                 Long pageSizeRaw) {
        requireAdmin(adminUserId);
        String status = ShareConstants.normalizeStatusFilter(statusRaw);
        String type = (typeRaw == null || typeRaw.isBlank() || "ALL".equalsIgnoreCase(typeRaw.trim()))
                ? null
                : requireResourceType(typeRaw);
        String keyword = keywordRaw == null ? null : keywordRaw.trim();
        if (keyword != null && keyword.isEmpty()) keyword = null;

        PracticePages.PageParam param = PracticePages.of(pageNumRaw, pageSizeRaw);
        long total = shareMapper.countAdminRequests(status, type, keyword);
        if (total == 0 || param.offset() >= total) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }
        List<QbResourceShare> rows = shareMapper.selectAdminRequestsPage(
                status, type, keyword, param.offset(), param.pageSize());
        if (rows == null || rows.isEmpty()) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }
        return PageVO.of(assembleRequestItems(rows), total, param.pageNum(), param.pageSize());
    }

    public ShareVOs.ShareRequestDetailVO getAdminRequestDetail(Long adminUserId,
                                                               String rawType,
                                                               Long resourceId,
                                                               Long questionPageRaw,
                                                               Long questionPageSizeRaw) {
        requireAdmin(adminUserId);
        String type = requireResourceType(rawType);
        if (resourceId == null || resourceId <= 0) {
            throw badRequest("资源 ID 不合法");
        }
        QbResourceShare share = shareMapper.selectByResource(type, resourceId);
        if (share == null) {
            throw notFound("未找到对应的共享申请记录");
        }
        List<ShareVOs.ShareRequestItemVO> summaries = assembleRequestItems(List.of(share));
        if (summaries.isEmpty()) {
            throw notFound("目标资源不存在或已被删除");
        }
        ShareVOs.ShareRequestItemVO summary = summaries.get(0);
        List<ShareVOs.ShareReviewLogVO> logs = loadRecentLogs(type, resourceId, 30);

        if (ShareConstants.TYPE_OJ_PROBLEM.equals(type)) {
            OjProblem p = ojProblemMapper.selectById(resourceId);
            if (p == null) {
                throw notFound("编程题不存在");
            }
            List<OjTestcase> cases = ojTestcaseMapper.selectByProblemId(resourceId);
            List<ShareVOs.ShareOjTestcaseVO> tcVos = cases == null ? List.of() : cases.stream()
                    .map(c -> new ShareVOs.ShareOjTestcaseVO(
                            c.getId(),
                            c.getSeq(),
                            c.getInputData() == null ? "" : c.getInputData(),
                            c.getExpectedOutput() == null ? "" : c.getExpectedOutput(),
                            c.getIsSample() != null && c.getIsSample() == 1
                    ))
                    .toList();
            ShareVOs.ShareOjPreviewVO ojPreview = new ShareVOs.ShareOjPreviewVO(
                    p.getId(),
                    p.getSubjectId(),
                    p.getTitle(),
                    p.getDescription(),
                    p.getTemplateCode(),
                    p.getDifficulty(),
                    p.getTimeLimitMs(),
                    p.getMemoryLimitMb(),
                    p.getStatus(),
                    tcVos
            );
            return new ShareVOs.ShareRequestDetailVO(summary, ojPreview, null, logs);
        }

        QbSubject subject = subjectMapper.selectById(resourceId);
        if (subject == null) {
            throw notFound("题库科目不存在");
        }
        PracticePages.PageParam qParam = PracticePages.of(
                questionPageRaw,
                questionPageSizeRaw == null ? 20L : Math.min(questionPageSizeRaw, 50L));
        long qPage = qParam.pageNum();
        long qSize = qParam.pageSize();
        long totalQ = questionMapper.selectCount(new LambdaQueryWrapper<QbQuestion>()
                .eq(QbQuestion::getSubjectId, resourceId));
        long enabledQ = questionMapper.selectCount(new LambdaQueryWrapper<QbQuestion>()
                .eq(QbQuestion::getSubjectId, resourceId)
                .eq(QbQuestion::getStatus, 1));
        long qPages = totalQ == 0 ? 0 : (totalQ + qSize - 1) / qSize;
        long offset = qParam.offset();

        List<QbQuestion> qRows = totalQ == 0 ? List.of() : questionMapper.selectList(
                new LambdaQueryWrapper<QbQuestion>()
                        .eq(QbQuestion::getSubjectId, resourceId)
                        .orderByAsc(QbQuestion::getSortOrder)
                        .orderByAsc(QbQuestion::getId)
                        .last("LIMIT " + offset + ", " + qSize));

        List<ShareVOs.ShareQuestionPreviewVO> previewQuestions = assembleQuestionPreviews(qRows);
        ShareVOs.ShareSubjectPreviewVO subjectPreview = new ShareVOs.ShareSubjectPreviewVO(
                subject.getId(),
                subject.getName(),
                subject.getDescription() == null ? "" : subject.getDescription(),
                subject.getStatus(),
                totalQ,
                enabledQ,
                qPage,
                qSize,
                qPages,
                previewQuestions
        );
        return new ShareVOs.ShareRequestDetailVO(summary, null, subjectPreview, logs);
    }

    @Transactional
    public ShareVOs.ShareStatusVO approve(Long adminUserId, String rawType, Long resourceId, String note) {
        requireAdmin(adminUserId);
        String type = requireResourceType(rawType);
        if (resourceId == null || resourceId <= 0) {
            throw badRequest("资源 ID 不合法");
        }
        QbResourceShare share = shareMapper.selectByResource(type, resourceId);
        if (share == null) {
            throw notFound("未找到对应的共享申请记录");
        }
        if (!ShareConstants.STATUS_PENDING.equals(share.getShareStatus())) {
            throw conflict("当前申请状态不是待审核（可能已被作者修改或撤回），请刷新列表");
        }
        // 通过前再次核验内容完整性
        validateContentReadyForShare(type, resourceId);

        String cleanNote = trimTo(note, 500);
        share.setShareStatus(ShareConstants.STATUS_APPROVED);
        share.setReviewerId(adminUserId);
        share.setReviewNote(cleanNote);
        share.setReviewedAt(new Date());
        shareMapper.updateById(share);

        invalidateVisibility(type, resourceId);
        appendLog(type, resourceId, adminUserId, ShareConstants.ACTION_APPROVE,
                ShareConstants.STATUS_PENDING, ShareConstants.STATUS_APPROVED,
                cleanNote == null || cleanNote.isBlank() ? "管理员审核通过，已全站共享" : cleanNote);
        return toStatusVo(share);
    }

    @Transactional
    public ShareVOs.ShareStatusVO reject(Long adminUserId, String rawType, Long resourceId, String note) {
        requireAdmin(adminUserId);
        String type = requireResourceType(rawType);
        if (resourceId == null || resourceId <= 0) {
            throw badRequest("资源 ID 不合法");
        }
        String cleanNote = trimTo(note, 500);
        if (cleanNote == null || cleanNote.isBlank()) {
            throw badRequest("驳回申请时请填写明确的驳回理由");
        }
        QbResourceShare share = shareMapper.selectByResource(type, resourceId);
        if (share == null) {
            throw notFound("未找到对应的共享申请记录");
        }
        if (!ShareConstants.STATUS_PENDING.equals(share.getShareStatus())) {
            throw conflict("仅待审核状态的申请可驳回，请刷新列表");
        }

        share.setShareStatus(ShareConstants.STATUS_REJECTED);
        share.setReviewerId(adminUserId);
        share.setReviewNote(cleanNote);
        share.setReviewedAt(new Date());
        shareMapper.updateById(share);

        invalidateVisibility(type, resourceId);
        appendLog(type, resourceId, adminUserId, ShareConstants.ACTION_REJECT,
                ShareConstants.STATUS_PENDING, ShareConstants.STATUS_REJECTED, cleanNote);
        return toStatusVo(share);
    }

    @Transactional
    public ShareVOs.ShareStatusVO forceUnshare(Long adminUserId, String rawType, Long resourceId, String note) {
        requireAdmin(adminUserId);
        String type = requireResourceType(rawType);
        if (resourceId == null || resourceId <= 0) {
            throw badRequest("资源 ID 不合法");
        }
        String cleanNote = trimTo(note, 500);
        if (cleanNote == null || cleanNote.isBlank()) {
            throw badRequest("强制下架共享时请填写说明理由");
        }
        QbResourceShare share = shareMapper.selectByResource(type, resourceId);
        if (share == null) {
            throw notFound("未找到对应的共享记录");
        }
        if (!ShareConstants.STATUS_APPROVED.equals(share.getShareStatus())) {
            throw conflict("当前资源未处于已共享状态，无法执行强制下架");
        }

        share.setShareStatus(ShareConstants.STATUS_REJECTED);
        share.setReviewerId(adminUserId);
        share.setReviewNote(cleanNote);
        share.setReviewedAt(new Date());
        shareMapper.updateById(share);

        invalidateVisibility(type, resourceId);
        appendLog(type, resourceId, adminUserId, ShareConstants.ACTION_FORCE_UNSHARE,
                ShareConstants.STATUS_APPROVED, ShareConstants.STATUS_REJECTED, cleanNote);
        return toStatusVo(share);
    }

    // ==================== 内部辅助方法 ====================

    private void requireAdmin(Long userId) {
        if (!userHelper.isSystemAdmin(userId)) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "仅系统管理员可访问共享审核中心");
        }
    }

    private void requireOwnedResource(Long userId, String type, Long resourceId) {
        if (ShareConstants.TYPE_SUBJECT.equals(type)) {
            SubjectGuards.requireOwnedPersonal(subjectMapper, userId, resourceId);
            return;
        }
        OjProblem problem = ojProblemMapper.selectById(resourceId);
        if (problem == null) {
            throw notFound("编程题不存在");
        }
        QbResourceShare share = shareMapper.selectByResource(ShareConstants.TYPE_OJ_PROBLEM, resourceId);
        if (share == null || !userId.equals(share.getOwnerId())) {
            throw forbidden("只能操作自己导入的个人编程题");
        }
    }

    private void validateSubmitPreconditions(Long userId, String type, Long resourceId) {
        requireOwnedResource(userId, type, resourceId);
        validateContentReadyForShare(type, resourceId);
    }

    private void validateContentReadyForShare(String type, Long resourceId) {
        if (ShareConstants.TYPE_SUBJECT.equals(type)) {
            QbSubject subject = subjectMapper.selectById(resourceId);
            if (subject == null) {
                throw notFound("科目不存在");
            }
            if (subject.getStatus() == null || subject.getStatus() != 1) {
                throw badRequest("停用中的科目不能申请共享，请先启用科目");
            }
            long enabledCount = questionMapper.selectCount(new LambdaQueryWrapper<QbQuestion>()
                    .eq(QbQuestion::getSubjectId, resourceId)
                    .eq(QbQuestion::getStatus, 1));
            if (enabledCount <= 0) {
                throw badRequest("该科目下至少需要 1 道启用中的题目才能申请共享");
            }
            return;
        }
        OjProblem p = ojProblemMapper.selectById(resourceId);
        if (p == null) {
            throw notFound("编程题不存在");
        }
        if (p.getStatus() == null || p.getStatus() != 1) {
            throw badRequest("已下架的编程题不能申请共享，请先启用题目");
        }
        if (p.getTitle() == null || p.getTitle().isBlank()
                || p.getDescription() == null || p.getDescription().isBlank()) {
            throw badRequest("请补全编程题标题和题面描述后再申请共享");
        }
        List<OjTestcase> cases = ojTestcaseMapper.selectByProblemId(resourceId);
        if (cases == null || cases.isEmpty()) {
            throw badRequest("编程题至少需要配置 1 条测试用例才能申请共享");
        }
    }

    private List<ShareVOs.ShareRequestItemVO> assembleRequestItems(List<QbResourceShare> rows) {
        Set<Long> subjectIds = new LinkedHashSet<>();
        Set<Long> ojIds = new LinkedHashSet<>();
        Set<Long> userIds = new LinkedHashSet<>();
        for (QbResourceShare r : rows) {
            if (ShareConstants.TYPE_SUBJECT.equals(r.getResourceType())) {
                subjectIds.add(r.getResourceId());
            } else if (ShareConstants.TYPE_OJ_PROBLEM.equals(r.getResourceType())) {
                ojIds.add(r.getResourceId());
            }
            if (r.getOwnerId() != null) userIds.add(r.getOwnerId());
            if (r.getReviewerId() != null) userIds.add(r.getReviewerId());
        }

        Map<Long, QbSubject> subjectMap = new HashMap<>();
        Map<Long, Long> subjectQCounts = new HashMap<>();
        if (!subjectIds.isEmpty()) {
            List<QbSubject> subjects = subjectMapper.selectBatchIds(subjectIds);
            if (subjects != null) {
                for (QbSubject s : subjects) subjectMap.put(s.getId(), s);
            }
            List<StatCountRow> cntRows = subjectMapper.countEnabledQuestionRows(subjectIds);
            if (cntRows != null) {
                for (StatCountRow row : cntRows) subjectQCounts.put(row.subjectId(), row.cnt());
            }
        }

        Map<Long, OjProblem> ojMap = new HashMap<>();
        Map<Long, OjTestcaseMapper.TestcaseCountRow> tcCountMap = new HashMap<>();
        if (!ojIds.isEmpty()) {
            List<OjProblem> problems = ojProblemMapper.selectBatchIds(ojIds);
            if (problems != null) {
                for (OjProblem p : problems) ojMap.put(p.getId(), p);
            }
            List<OjTestcaseMapper.TestcaseCountRow> tcRows = ojTestcaseMapper.countByProblemIds(ojIds);
            if (tcRows != null) {
                for (OjTestcaseMapper.TestcaseCountRow row : tcRows) tcCountMap.put(row.problemId(), row);
            }
        }

        Map<Long, CommunityVOs.UserBriefVO> users = userHelper.loadUserBriefs(userIds);
        List<ShareVOs.ShareRequestItemVO> out = new ArrayList<>(rows.size());
        for (QbResourceShare r : rows) {
            CommunityVOs.UserBriefVO owner = users.getOrDefault(
                    r.getOwnerId(), CommunityUserHelper.fallbackBrief(r.getOwnerId()));
            CommunityVOs.UserBriefVO reviewer = r.getReviewerId() == null
                    ? null
                    : users.getOrDefault(r.getReviewerId(), CommunityUserHelper.fallbackBrief(r.getReviewerId()));

            if (ShareConstants.TYPE_SUBJECT.equals(r.getResourceType())) {
                QbSubject s = subjectMap.get(r.getResourceId());
                if (s == null) continue;
                out.add(new ShareVOs.ShareRequestItemVO(
                        r.getId(),
                        r.getResourceType(),
                        r.getResourceId(),
                        s.getName(),
                        s.getDescription() == null ? "" : s.getDescription(),
                        s.getStatus(),
                        r.getOwnerId(),
                        owner.displayName(),
                        owner.avatarUrl(),
                        r.getShareStatus(),
                        r.getSubmitNote(),
                        r.getReviewerId(),
                        reviewer == null ? null : reviewer.displayName(),
                        r.getReviewNote(),
                        CommunityUserHelper.toMillis(r.getSubmittedAt()),
                        CommunityUserHelper.toMillis(r.getReviewedAt()),
                        subjectQCounts.getOrDefault(s.getId(), 0L),
                        null,
                        null
                ));
            } else if (ShareConstants.TYPE_OJ_PROBLEM.equals(r.getResourceType())) {
                OjProblem p = ojMap.get(r.getResourceId());
                if (p == null) continue;
                OjTestcaseMapper.TestcaseCountRow tc = tcCountMap.get(p.getId());
                long totalCases = tc == null ? 0L : tc.totalCount();
                long sampleCases = tc == null ? 0L : tc.sampleCount();
                String brief = p.getDescription() == null ? "" : trimTo(p.getDescription().replace('\n', ' '), 160);
                out.add(new ShareVOs.ShareRequestItemVO(
                        r.getId(),
                        r.getResourceType(),
                        r.getResourceId(),
                        p.getTitle(),
                        brief == null ? "" : brief,
                        p.getStatus(),
                        r.getOwnerId(),
                        owner.displayName(),
                        owner.avatarUrl(),
                        r.getShareStatus(),
                        r.getSubmitNote(),
                        r.getReviewerId(),
                        reviewer == null ? null : reviewer.displayName(),
                        r.getReviewNote(),
                        CommunityUserHelper.toMillis(r.getSubmittedAt()),
                        CommunityUserHelper.toMillis(r.getReviewedAt()),
                        totalCases,
                        p.getDifficulty(),
                        sampleCases
                ));
            }
        }
        return out;
    }

    private List<ShareVOs.ShareQuestionPreviewVO> assembleQuestionPreviews(List<QbQuestion> questions) {
        if (questions == null || questions.isEmpty()) {
            return List.of();
        }
        List<Long> qIds = questions.stream().map(QbQuestion::getId).toList();
        Map<Long, List<QbQuestionOption>> optsByQ = new HashMap<>();
        List<QbQuestionOption> allOpts = optionMapper.selectDisplayOptionsByQuestions(qIds);
        if (allOpts != null) {
            for (QbQuestionOption opt : allOpts) {
                optsByQ.computeIfAbsent(opt.getQuestionId(), k -> new ArrayList<>()).add(opt);
            }
        }

        List<ShareVOs.ShareQuestionPreviewVO> out = new ArrayList<>(questions.size());
        for (QbQuestion q : questions) {
            Set<String> correctKeys = extractCorrectOptionKeys(q.getType(), q.getAnswerJson());
            List<QbQuestionOption> rawOpts = optsByQ.getOrDefault(q.getId(), List.of());
            List<ShareVOs.ShareQuestionOptionVO> optVos = rawOpts.stream()
                    .map(o -> new ShareVOs.ShareQuestionOptionVO(
                            o.getOptionKey(),
                            o.getContent(),
                            correctKeys.contains(o.getOptionKey())))
                    .toList();
            out.add(new ShareVOs.ShareQuestionPreviewVO(
                    q.getId(),
                    q.getType(),
                    TYPE_NAMES.getOrDefault(q.getType(), "练习题"),
                    q.getTitle(),
                    optVos,
                    q.getAnswerJson() == null ? "" : q.getAnswerJson(),
                    q.getAnalysis() == null ? "" : q.getAnalysis(),
                    q.getDifficulty() == null ? 2 : q.getDifficulty(),
                    parseStringList(q.getTagsJson()),
                    q.getStatus() == null ? 1 : q.getStatus()
            ));
        }
        return out;
    }

    private Set<String> extractCorrectOptionKeys(Integer type, String answerJson) {
        if (type == null || (type != 1 && type != 2) || answerJson == null || answerJson.isBlank()) {
            return Set.of();
        }
        try {
            if (type == 1) {
                String k = MAPPER.readValue(answerJson, String.class);
                return k == null ? Set.of() : Set.of(k.trim().toUpperCase());
            }
            List<String> keys = MAPPER.readValue(answerJson, new TypeReference<List<String>>() {
            });
            Set<String> set = new LinkedHashSet<>();
            if (keys != null) {
                for (String k : keys) {
                    if (k != null) set.add(k.trim().toUpperCase());
                }
            }
            return set;
        } catch (Exception ignored) {
            return Set.of();
        }
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> list = MAPPER.readValue(json, new TypeReference<List<String>>() {
            });
            return list == null ? List.of() : list;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private List<ShareVOs.ShareReviewLogVO> loadRecentLogs(String type, Long resourceId, int limit) {
        List<QbShareReviewLog> rows = logMapper.selectRecentByResource(type, resourceId, limit);
        if (rows == null || rows.isEmpty()) return List.of();
        Set<Long> opIds = new LinkedHashSet<>();
        for (QbShareReviewLog row : rows) {
            if (row.getOperatorId() != null) opIds.add(row.getOperatorId());
        }
        Map<Long, CommunityVOs.UserBriefVO> users = userHelper.loadUserBriefs(opIds);
        return rows.stream().map(row -> {
            CommunityVOs.UserBriefVO op = users.getOrDefault(
                    row.getOperatorId(), CommunityUserHelper.fallbackBrief(row.getOperatorId()));
            return new ShareVOs.ShareReviewLogVO(
                    row.getId(),
                    row.getResourceType(),
                    row.getResourceId(),
                    row.getOperatorId(),
                    op.displayName(),
                    row.getAction(),
                    row.getFromStatus(),
                    row.getToStatus(),
                    row.getNote(),
                    CommunityUserHelper.toMillis(row.getCreatedAt())
            );
        }).toList();
    }

    private void appendLog(String type, Long resourceId, Long operatorId,
                           String action, String fromStatus, String toStatus, String note) {
        QbShareReviewLog log = new QbShareReviewLog();
        log.setResourceType(type);
        log.setResourceId(resourceId);
        log.setOperatorId(operatorId);
        log.setAction(action);
        log.setFromStatus(fromStatus);
        log.setToStatus(toStatus);
        log.setNote(note);
        logMapper.insert(log);
    }

    private static ShareVOs.ShareStatusVO toStatusVo(QbResourceShare s) {
        return new ShareVOs.ShareStatusVO(
                s.getResourceType(),
                s.getResourceId(),
                s.getOwnerId(),
                s.getShareStatus(),
                s.getSubmitNote(),
                s.getReviewerId(),
                s.getReviewNote(),
                CommunityUserHelper.toMillis(s.getSubmittedAt()),
                CommunityUserHelper.toMillis(s.getReviewedAt())
        );
    }

    private static String requireResourceType(String raw) {
        String normalized = ShareConstants.normalizeResourceType(raw);
        if (normalized == null) {
            throw badRequest("不支持的资源类型，必须是 SUBJECT 或 OJ_PROBLEM");
        }
        return normalized;
    }

    private static String trimTo(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() <= max ? t : t.substring(0, max);
    }

    private static PracticeException badRequest(String msg) {
        return new PracticeException(PracticeErrorCode.BAD_REQUEST, msg);
    }

    private static PracticeException notFound(String msg) {
        return new PracticeException(PracticeErrorCode.NOT_FOUND, msg);
    }

    private static PracticeException forbidden(String msg) {
        return new PracticeException(PracticeErrorCode.FORBIDDEN, msg);
    }

    private static PracticeException conflict(String msg) {
        return new PracticeException(PracticeErrorCode.CONFLICT, msg);
    }
}
