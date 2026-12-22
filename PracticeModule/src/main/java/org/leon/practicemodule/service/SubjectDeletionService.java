package org.leon.practicemodule.service;

import org.leon.practicemodule.cache.CacheInvalidator;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.QbUserSubjectResetMapper;
import org.leon.practicemodule.mapper.StatCountRow;
import org.leon.practicemodule.mapper.SubjectCleanupMapper;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.pojo.vo.SubjectDeleteVOs;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.ShareConstants;
import org.leon.practicemodule.share.service.ShareReviewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 题库删除与清理管理服务。
 *
 * <p>权限口径：
 * <ul>
 *   <li>普通用户：仅可查询并删除自己创建的个人题库（含已停用、已提交/已共享的个人题库）；</li>
 *   <li>系统管理员：可查询并删除全站任意题库（含内置公共题库、社区共享题库与个人题库）。</li>
 * </ul>
 * 删除时在单库事务内级联清理题目、选项、套卷、导入记录、共享审核日志及全站用户作答/错题/收藏/统计/考试记录。
 */
@Service
public class SubjectDeletionService {

    public static final int MAX_BATCH_DELETE = 50;

    private final QbSubjectMapper subjectMapper;
    private final SubjectCleanupMapper cleanupMapper;
    private final ResourceShareMapper shareMapper;
    private final ShareReviewService shareReviewService;
    private final CommunityUserHelper userHelper;
    private CacheInvalidator cacheInvalidator;
    private QbUserSubjectResetMapper resetMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setCacheInvalidator(CacheInvalidator cacheInvalidator) {
        this.cacheInvalidator = cacheInvalidator;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setResetMapper(QbUserSubjectResetMapper resetMapper) {
        this.resetMapper = resetMapper;
    }

    @Autowired
    public SubjectDeletionService(QbSubjectMapper subjectMapper,
                                  SubjectCleanupMapper cleanupMapper,
                                  @Autowired(required = false) ResourceShareMapper shareMapper,
                                  @Autowired(required = false) ShareReviewService shareReviewService,
                                  @Autowired(required = false) CommunityUserHelper userHelper) {
        this.subjectMapper = subjectMapper;
        this.cleanupMapper = cleanupMapper;
        this.shareMapper = shareMapper;
        this.shareReviewService = shareReviewService;
        this.userHelper = userHelper;
    }

    /** 查询当前用户有权删除的全部题库清单（固定批量查询，无 N+1） */
    public List<SubjectDeleteVOs.ManageableSubjectVO> listManageableSubjects(Long userId) {
        if (userId == null || userId <= 0) {
            throw new PracticeException(PracticeErrorCode.IDENTITY_MISSING, "用户身份缺失，请重新登录");
        }
        boolean isAdmin = isAdmin(userId);
        List<QbSubject> subjects = isAdmin
                ? subjectMapper.selectAllSubjectsForManage()
                : subjectMapper.selectPersonalSubjects(userId);
        if (subjects == null || subjects.isEmpty()) {
            return List.of();
        }

        List<Long> ids = subjects.stream().map(QbSubject::getId).toList();
        Map<Long, Long> totalQuestions = toCountMap(subjectMapper.countAllQuestionRows(ids));
        Map<Long, Long> enabledQuestions = toCountMap(subjectMapper.countEnabledQuestionRows(ids));
        Map<Long, Long> totalPapers = toCountMap(subjectMapper.countAllPaperRows(ids));

        Map<Long, QbResourceShare> shareMap = Collections.emptyMap();
        if (shareMapper != null) {
            List<QbResourceShare> shares = shareMapper.selectByResources(ShareConstants.TYPE_SUBJECT, ids);
            if (shares != null && !shares.isEmpty()) {
                shareMap = new HashMap<>(shares.size());
                for (QbResourceShare r : shares) {
                    shareMap.put(r.getResourceId(), r);
                }
            }
        }

        Map<Long, CommunityVOs.UserBriefVO> ownerBriefs = Collections.emptyMap();
        if (userHelper != null) {
            Set<Long> ownerIds = new LinkedHashSet<>();
            for (QbSubject s : subjects) {
                if (!SubjectGuards.isPublicSubject(s) && s.getOwnerId() != null) {
                    ownerIds.add(s.getOwnerId());
                }
            }
            if (!ownerIds.isEmpty()) {
                ownerBriefs = userHelper.loadUserBriefs(ownerIds);
            }
        }

        List<SubjectDeleteVOs.ManageableSubjectVO> result = new ArrayList<>(subjects.size());
        for (QbSubject s : subjects) {
            boolean builtinPublic = SubjectGuards.isPublicSubject(s);
            Long ownerId = s.getOwnerId() == null ? PaperLoad.PUBLIC_OWNER : s.getOwnerId();
            boolean ownedByMe = !builtinPublic && userId.equals(ownerId);
            QbResourceShare share = shareMap.get(s.getId());
            boolean approvedShare = !builtinPublic
                    && share != null
                    && ShareConstants.STATUS_APPROVED.equals(share.getShareStatus());

            String scope;
            if (builtinPublic) {
                scope = "PUBLIC";
            } else if (approvedShare) {
                scope = "SHARED";
            } else {
                scope = "PERSONAL";
            }

            String ownerName;
            if (builtinPublic) {
                ownerName = "系统公共题库";
            } else {
                CommunityVOs.UserBriefVO brief = ownerBriefs.get(ownerId);
                ownerName = brief == null ? ("用户#" + ownerId) : brief.displayName();
            }

            String shareStatus = builtinPublic
                    ? null
                    : (share == null ? ShareConstants.STATUS_PRIVATE : share.getShareStatus());

            SubjectDeleteVOs.ManageableSubjectVO vo = new SubjectDeleteVOs.ManageableSubjectVO();
            vo.setId(s.getId());
            vo.setName(s.getName());
            vo.setSubjectKey(s.getSubjectKey());
            vo.setIcon(s.getIcon() == null ? "" : s.getIcon());
            vo.setDescription(s.getDescription() == null ? "" : s.getDescription());
            vo.setOwnerId(ownerId);
            vo.setOwnerName(ownerName);
            vo.setScope(scope);
            vo.setPersonal(ownedByMe);
            vo.setShared(approvedShare);
            vo.setCanDelete(ownedByMe || isAdmin);
            vo.setShareStatus(shareStatus);
            vo.setStatus(s.getStatus() == null ? 1 : s.getStatus());
            vo.setQuestionCount(totalQuestions.getOrDefault(s.getId(), 0L));
            vo.setEnabledQuestionCount(enabledQuestions.getOrDefault(s.getId(), 0L));
            vo.setPaperCount(totalPapers.getOrDefault(s.getId(), 0L));
            vo.setCreatedAt(s.getCreatedAt() == null ? null : s.getCreatedAt().getTime());
            vo.setUpdatedAt(s.getUpdatedAt() == null ? null : s.getUpdatedAt().getTime());
            result.add(vo);
        }
        return result;
    }

    /** 删除单个题库（作者可删本人个人题库；系统管理员可删任意题库） */
    @Transactional
    public SubjectDeleteVOs.SubjectDeleteResultVO deleteSubject(Long userId, Long subjectId, boolean cascade) {
        if (userId == null || userId <= 0) {
            throw new PracticeException(PracticeErrorCode.IDENTITY_MISSING, "用户身份缺失，请重新登录");
        }
        if (subjectId == null || subjectId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "题库 ID 不合法");
        }
        QbSubject subject = subjectMapper.selectById(subjectId);
        if (subject == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "题库不存在或已被删除");
        }
        boolean isAdmin = isAdmin(userId);
        requireDeletable(userId, isAdmin, subject);
        return executeDeleteSubject(subject, cascade);
    }

    /** 批量删除题库（事务内先全量校验权限与级联开关，再原子执行删除） */
    @Transactional
    public SubjectDeleteVOs.BatchDeleteSubjectsResultVO batchDeleteSubjects(Long userId,
                                                                            List<Long> rawSubjectIds,
                                                                            boolean cascade) {
        if (userId == null || userId <= 0) {
            throw new PracticeException(PracticeErrorCode.IDENTITY_MISSING, "用户身份缺失，请重新登录");
        }
        if (rawSubjectIds == null || rawSubjectIds.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请至少选择一个要删除的题库");
        }
        Set<Long> dedup = new LinkedHashSet<>();
        for (Long id : rawSubjectIds) {
            if (id == null || id <= 0) {
                throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "存在不合法的题库 ID");
            }
            dedup.add(id);
        }
        if (dedup.size() > MAX_BATCH_DELETE) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "单次最多批量删除 " + MAX_BATCH_DELETE + " 个题库");
        }

        boolean isAdmin = isAdmin(userId);
        List<QbSubject> targets = new ArrayList<>(dedup.size());
        for (Long id : dedup) {
            QbSubject subject = subjectMapper.selectById(id);
            if (subject == null) {
                throw new PracticeException(PracticeErrorCode.NOT_FOUND, "题库 #" + id + " 不存在或已被删除");
            }
            requireDeletable(userId, isAdmin, subject);
            targets.add(subject);
        }

        int totalQuestions = 0;
        int totalPapers = 0;
        List<Long> deletedIds = new ArrayList<>(targets.size());
        for (QbSubject subject : targets) {
            SubjectDeleteVOs.SubjectDeleteResultVO one = executeDeleteSubject(subject, cascade);
            deletedIds.add(one.getSubjectId());
            totalQuestions += one.getDeletedQuestions();
            totalPapers += one.getDeletedPapers();
        }

        return new SubjectDeleteVOs.BatchDeleteSubjectsResultVO(
                deletedIds.size(),
                deletedIds,
                totalQuestions,
                totalPapers
        );
    }

    private SubjectDeleteVOs.SubjectDeleteResultVO executeDeleteSubject(QbSubject subject, boolean cascade) {
        Long subjectId = subject.getId();
        List<Long> qIds = safeList(cleanupMapper.selectQuestionIdsBySubject(subjectId));
        long paperCount = cleanupMapper.countPapersBySubject(subjectId);
        if (!cascade && (!qIds.isEmpty() || paperCount > 0)) {
            throw new PracticeException(PracticeErrorCode.CONFLICT,
                    "题库「" + subject.getName() + "」下仍有 " + qIds.size() + " 道题目和 " + paperCount
                            + " 份套卷，请确认级联删除或先清空数据");
        }

        List<Long> batchIds = safeList(cleanupMapper.selectBatchIdsBySubject(subjectId));
        int deletedBatches = 0;
        if (!batchIds.isEmpty()) {
            cleanupMapper.deleteBatchItemsByBatchIds(batchIds);
            deletedBatches = cleanupMapper.deleteBatchesBySubject(subjectId);
        }

        int deletedPapers = paperCount > 0 ? cleanupMapper.deletePapersBySubject(subjectId) : 0;

        int deletedQuestions = 0;
        if (!qIds.isEmpty()) {
            cleanupMapper.deleteBatchItemsByQuestionIds(qIds);
            cleanupMapper.deleteOptionsByQuestionIds(qIds);
            deletedQuestions = cleanupMapper.deleteQuestionsByIds(qIds);
        }

        int deletedAnswerRecords = cleanupMapper.deleteAnswerRecordsBySubject(subjectId);
        int deletedWrongs = cleanupMapper.deleteWrongsBySubject(subjectId);
        int deletedFavorites = cleanupMapper.deleteFavoritesBySubject(subjectId);
        cleanupMapper.deleteSubjectStatsBySubject(subjectId);
        if (resetMapper != null) {
            resetMapper.deleteBySubject(subjectId);
        }
        int deletedAttempts = cleanupMapper.deleteExamAttemptsBySubject(subjectId);

        subjectMapper.deleteById(subjectId);
        if (shareReviewService != null) {
            shareReviewService.cleanupDeletedResource(ShareConstants.TYPE_SUBJECT, subjectId);
        }
        if (cacheInvalidator != null) {
            cacheInvalidator.onQuestionsDeleted(qIds, subjectId);
        }

        return new SubjectDeleteVOs.SubjectDeleteResultVO(
                subjectId,
                subject.getName(),
                deletedQuestions,
                deletedPapers,
                deletedBatches,
                deletedAnswerRecords,
                deletedWrongs,
                deletedFavorites,
                deletedAttempts
        );
    }

    private void requireDeletable(Long userId, boolean isAdmin, QbSubject subject) {
        if (isAdmin) {
            return;
        }
        boolean builtinPublic = SubjectGuards.isPublicSubject(subject);
        boolean ownedByMe = !builtinPublic && subject.getOwnerId() != null && subject.getOwnerId().equals(userId);
        if (!ownedByMe) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN,
                    "无权删除题库「" + subject.getName() + "」（仅题库创建者或系统管理员可删除）");
        }
    }

    private boolean isAdmin(Long userId) {
        return userHelper != null && userHelper.isSystemAdmin(userId);
    }

    private static Map<Long, Long> toCountMap(List<StatCountRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> map = new HashMap<>(rows.size());
        for (StatCountRow r : rows) {
            if (r != null && r.subjectId() != null) {
                map.put(r.subjectId(), r.cnt());
            }
        }
        return map;
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }
}
