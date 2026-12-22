package org.leon.practicemodule.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import org.leon.practicemodule.cache.CacheKeys;
import org.leon.practicemodule.cache.PracticeCache;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.QbUserSubjectStatMapper;
import org.leon.practicemodule.mapper.StatCountRow;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.pojo.QbUserSubjectStat;
import org.leon.practicemodule.pojo.vo.SubjectItemVO;
import org.leon.practicemodule.service.PaperLoad;
import org.leon.practicemodule.service.SubjectGuards;
import org.leon.practicemodule.service.SubjectService;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.leon.practicemodule.share.pojo.QbResourceShare;
import org.leon.practicemodule.share.pojo.ShareConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 固定批量查询：科目列表、我的统计、题数聚合、共享元数据与作者昵称。
 * 绝不在科目循环里查库——题库入口页一屏十几格，N+1 在这个接口最容易复现。
 */
@Service
public class SubjectServiceImpl implements SubjectService {

    private final QbSubjectMapper subjectMapper;
    private final QbUserSubjectStatMapper statMapper;
    private final ResourceShareMapper shareMapper;
    private final CommunityUserHelper userHelper;

    /** 可选注入：单测构造的服务无缓存，行为不变 */
    @Autowired(required = false)
    private PracticeCache cache;

    private static final TypeReference<List<SubjectItemVO>> SUBJECT_LIST_TYPE = new TypeReference<>() {};

    public SubjectServiceImpl(QbSubjectMapper subjectMapper, QbUserSubjectStatMapper statMapper) {
        this(subjectMapper, statMapper, null, null);
    }

    @Autowired
    public SubjectServiceImpl(QbSubjectMapper subjectMapper,
                              QbUserSubjectStatMapper statMapper,
                              ResourceShareMapper shareMapper,
                              CommunityUserHelper userHelper) {
        this.subjectMapper = subjectMapper;
        this.statMapper = statMapper;
        this.shareMapper = shareMapper;
        this.userHelper = userHelper;
    }

    @Override
    public List<SubjectItemVO> listSubjects(Long userId) {
        if (cache != null && userId != null) {
            List<SubjectItemVO> cached = cache.get(CacheKeys.subjectList(userId), SUBJECT_LIST_TYPE);
            if (cached != null) {
                return cached;
            }
        }
        List<SubjectItemVO> result = loadSubjects(userId);
        if (cache != null && userId != null) {
            cache.set(CacheKeys.subjectList(userId), result, CacheKeys.DYNAMIC_TTL);
        }
        return result;
    }

    private List<SubjectItemVO> loadSubjects(Long userId) {
        List<QbSubject> subjects = subjectMapper.selectVisibleEnabledSubjects(userId);
        if (subjects.isEmpty()) {
            return List.of();
        }
        List<Long> ids = subjects.stream().map(QbSubject::getId).toList();

        Map<Long, QbUserSubjectStat> statBySubject = new HashMap<>();
        for (QbUserSubjectStat stat : statMapper.selectByUserAndSubjects(userId, ids)) {
            statBySubject.put(stat.getSubjectId(), stat);
        }

        Map<Long, Long> countBySubject = new HashMap<>();
        for (StatCountRow row : subjectMapper.countEnabledQuestionRows(ids)) {
            countBySubject.put(row.subjectId(), row.cnt());
        }

        Map<Long, QbResourceShare> shareBySubject = Collections.emptyMap();
        if (shareMapper != null) {
            List<QbResourceShare> shares = shareMapper.selectByResources(ShareConstants.TYPE_SUBJECT, ids);
            if (shares != null && !shares.isEmpty()) {
                shareBySubject = new HashMap<>(shares.size());
                for (QbResourceShare r : shares) {
                    shareBySubject.put(r.getResourceId(), r);
                }
            }
        }

        Map<Long, CommunityVOs.UserBriefVO> authorBriefs = Collections.emptyMap();
        if (userHelper != null) {
            Set<Long> authorIds = new LinkedHashSet<>();
            for (QbSubject s : subjects) {
                if (!SubjectGuards.isPublicSubject(s) && s.getOwnerId() != null) {
                    authorIds.add(s.getOwnerId());
                }
            }
            if (!authorIds.isEmpty()) {
                authorBriefs = userHelper.loadUserBriefs(authorIds);
            }
        }

        Map<Long, QbResourceShare> finalShares = shareBySubject;
        Map<Long, CommunityVOs.UserBriefVO> finalAuthors = authorBriefs;
        boolean isAdmin = userHelper != null && userHelper.isSystemAdmin(userId);
        return subjects.stream()
                .map(s -> toVo(userId, isAdmin, s, statBySubject.get(s.getId()),
                        countBySubject.getOrDefault(s.getId(), 0L),
                        finalShares.get(s.getId()),
                        finalAuthors))
                .toList();
    }

    private SubjectItemVO toVo(Long userId,
                               boolean isAdmin,
                               QbSubject subject,
                               QbUserSubjectStat stat,
                               long questionCount,
                               QbResourceShare share,
                               Map<Long, CommunityVOs.UserBriefVO> authors) {
        SubjectItemVO vo = new SubjectItemVO();
        vo.setId(subject.getId());
        vo.setName(subject.getName());
        vo.setSubjectKey(subject.getSubjectKey());
        vo.setIcon(subject.getIcon());
        vo.setDescription(subject.getDescription());
        Long ownerId = subject.getOwnerId() == null ? PaperLoad.PUBLIC_OWNER : subject.getOwnerId();
        vo.setOwnerId(ownerId);

        boolean builtinPublic = SubjectGuards.isPublicSubject(subject);
        boolean ownedByMe = !builtinPublic && userId != null && ownerId.equals(userId);
        boolean approvedShare = share != null && ShareConstants.STATUS_APPROVED.equals(share.getShareStatus());

        // 对非作者而言，审核通过的他人共享科目归入公共/共享视图（personal=false, shared=true）
        vo.setPersonal(ownedByMe);
        vo.setShared(!builtinPublic && approvedShare);
        vo.setCanDelete(ownedByMe || isAdmin);
        if (builtinPublic) {
            vo.setShareStatus(null);
            vo.setAuthorName(null);
        } else {
            vo.setShareStatus(share == null ? ShareConstants.STATUS_PRIVATE : share.getShareStatus());
            if (!ownedByMe && approvedShare) {
                CommunityVOs.UserBriefVO author = authors.get(ownerId);
                vo.setAuthorName(author == null ? ("学员#" + ownerId) : author.displayName());
            } else {
                vo.setAuthorName(null);
            }
        }

        vo.setQuestionCount(questionCount);
        if (stat == null) {
            vo.setMyTotal(0);
            vo.setMyCorrect(0);
            vo.setMyAccuracy(0.0);
            vo.setLastAnswerAt(null);
            return vo;
        }
        vo.setMyTotal(stat.getTotalCount() == null ? 0 : stat.getTotalCount());
        vo.setMyCorrect(stat.getCorrectCount() == null ? 0 : stat.getCorrectCount());
        vo.setMyAccuracy(accuracy(vo.getMyCorrect(), vo.getMyTotal()));
        vo.setLastAnswerAt(stat.getLastAnswerAt() == null ? null : stat.getLastAnswerAt().getTime());
        return vo;
    }

    /** 除零守卫：total=0 返回 0 而不是 NaN —— NaN 序列化进 JSON 会直接抛异常 */
    static double accuracy(long correct, long total) {
        if (total <= 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(correct)
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
