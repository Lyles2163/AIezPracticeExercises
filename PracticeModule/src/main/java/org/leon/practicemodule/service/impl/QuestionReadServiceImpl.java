package org.leon.practicemodule.service.impl;

import org.leon.practicemodule.cache.CachedQuestion;
import org.leon.practicemodule.cache.SubjectQuestionBankCache;
import org.leon.practicemodule.cache.SubjectQuestionIndexEntry;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.LatestAnswerRow;
import org.leon.practicemodule.mapper.QbQuestionMapper;
import org.leon.practicemodule.mapper.QbQuestionOptionMapper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.QbUserAnswerRecordMapper;
import org.leon.practicemodule.mapper.QbUserFavoriteMapper;
import org.leon.practicemodule.mapper.QbUserSubjectResetMapper;
import org.leon.practicemodule.mapper.QbUserWrongMapper;
import org.leon.practicemodule.mapper.QuestionPageRow;
import org.leon.practicemodule.pojo.QbQuestion;
import org.leon.practicemodule.pojo.QbQuestionOption;
import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.pojo.vo.QuestionBatchItemVO;
import org.leon.practicemodule.pojo.vo.QuestionCurrentVO;
import org.leon.practicemodule.pojo.vo.QuestionItemVO;
import org.leon.practicemodule.pojo.vo.QuestionStudyVO;
import org.leon.practicemodule.pojo.vo.QuestionVO;
import org.leon.practicemodule.service.AnswerStatus;
import org.leon.practicemodule.service.LatestAnswers;
import org.leon.practicemodule.service.PracticeMasker;
import org.leon.practicemodule.service.PracticePages;
import org.leon.practicemodule.service.QuestionReadService;
import org.leon.practicemodule.service.SubjectGuards;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 题库读侧。
 *
 * <p>接入 {@link SubjectQuestionBankCache} 后，公开/共享科目启动预热、个人科目首次进科整科批量入缓存：
 * <ul>
 *   <li>{@link #page}：从整科轻量目录直接内存切片，零 {@code qb_question} SQL；</li>
 *   <li>{@link #batch}：单次 Redis {@code HMGET} 批量返回脱敏题目，供前端本地 0ms 切题；</li>
 *   <li>{@link #studyPage}：复用同一份整科 Hash 返回题干+答案+解析，零查题表/选项表 SQL；</li>
 *   <li>{@link #current}：从整科 Hash O(1) 取题并直接带出 {@code index}，去掉重复科目校验与关联子查询 COUNT(*)。</li>
 * </ul>
 * 现有构造器单测不注入 {@code bankCache} 时自动回源到原 mapper 逻辑，完全兼容。
 */
@Service
public class QuestionReadServiceImpl implements QuestionReadService {

    private static final long DEFAULT_BATCH_SIZE = 50L;

    private final QbQuestionMapper questionMapper;
    private final QbUserAnswerRecordMapper recordMapper;
    private final QbUserFavoriteMapper favoriteMapper;
    private final QbSubjectMapper subjectMapper;
    private final QbUserWrongMapper wrongMapper;
    private final QbQuestionOptionMapper optionMapper;
    private final PracticeMasker masker;
    private final ResourceShareMapper shareMapper;

    /** 可选注入：整科题库缓存，生产由 Spring 装配；单测未注入时自动回源 */
    @Autowired(required = false)
    private SubjectQuestionBankCache bankCache;

    /** 可选注入：无损重置水位表，未装配时默认水位 0，兼容所有既有构造器单测 */
    @Autowired(required = false)
    private QbUserSubjectResetMapper resetMapper;

    public void setBankCache(SubjectQuestionBankCache bankCache) {
        this.bankCache = bankCache;
    }

    public void setResetMapper(QbUserSubjectResetMapper resetMapper) {
        this.resetMapper = resetMapper;
    }

    public QuestionReadServiceImpl(QbQuestionMapper questionMapper,
                                   QbUserAnswerRecordMapper recordMapper,
                                   QbUserFavoriteMapper favoriteMapper,
                                   QbSubjectMapper subjectMapper,
                                   QbUserWrongMapper wrongMapper,
                                   QbQuestionOptionMapper optionMapper,
                                   PracticeMasker masker) {
        this(questionMapper, recordMapper, favoriteMapper, subjectMapper,
                wrongMapper, optionMapper, masker, null);
    }

    @Autowired
    public QuestionReadServiceImpl(QbQuestionMapper questionMapper,
                                   QbUserAnswerRecordMapper recordMapper,
                                   QbUserFavoriteMapper favoriteMapper,
                                   QbSubjectMapper subjectMapper,
                                   QbUserWrongMapper wrongMapper,
                                   QbQuestionOptionMapper optionMapper,
                                   PracticeMasker masker,
                                   ResourceShareMapper shareMapper) {
        this.questionMapper = questionMapper;
        this.recordMapper = recordMapper;
        this.favoriteMapper = favoriteMapper;
        this.subjectMapper = subjectMapper;
        this.wrongMapper = wrongMapper;
        this.optionMapper = optionMapper;
        this.masker = masker;
        this.shareMapper = shareMapper;
    }

    @Override
    public PageVO<QuestionItemVO> page(Long userId, Long subjectId, Long pageNum, Long pageSize) {
        PracticePages.PageParam param = PracticePages.of(pageNum, pageSize);
        requireVisibleSubject(userId, subjectId);

        if (bankCache != null) {
            List<SubjectQuestionIndexEntry> all = bankCache.getSubjectIndex(subjectId);
            long total = all.size();
            if (total == 0 || param.offset() >= total) {
                return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
            }
            int from = (int) param.offset();
            int to = (int) Math.min(param.offset() + param.pageSize(), total);
            List<SubjectQuestionIndexEntry> slice = all.subList(from, to);
            return PageVO.of(toItemsFromIndex(userId, subjectId, slice), total, param.pageNum(), param.pageSize());
        }

        long total = questionMapper.countEnabledBySubject(subjectId);
        if (total == 0 || param.offset() >= total) {
            // 越界页也照回真 total：前端要用它算总页数，给 0 就是把"还有题"说成"没题"
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }
        List<QuestionPageRow> rows =
                questionMapper.selectEnabledPage(subjectId, param.offset(), param.pageSize());
        return PageVO.of(toItems(userId, subjectId, param.offset(), rows), total, param.pageNum(), param.pageSize());
    }

    @Override
    public PageVO<QuestionBatchItemVO> batch(Long userId, Long subjectId, Long pageNum, Long pageSize) {
        PracticePages.PageParam param = PracticePages.of(pageNum, pageSize == null ? DEFAULT_BATCH_SIZE : pageSize);
        requireVisibleSubject(userId, subjectId);

        if (bankCache != null) {
            List<SubjectQuestionIndexEntry> all = bankCache.getSubjectIndex(subjectId);
            long total = all.size();
            if (total == 0 || param.offset() >= total) {
                return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
            }
            int from = (int) param.offset();
            int to = (int) Math.min(param.offset() + param.pageSize(), total);
            List<SubjectQuestionIndexEntry> slice = all.subList(from, to);
            List<Long> ids = slice.stream().map(SubjectQuestionIndexEntry::getQuestionId).toList();

            Map<Long, CachedQuestion> cachedMap = bankCache.getQuestionsInSubject(subjectId, ids);
            long watermark = resetWatermark(userId, subjectId);
            Map<Long, LatestAnswerRow> latest = LatestAnswers.byQuestionAfter(recordMapper, userId, ids, watermark);
            Set<Long> favorited = ids.isEmpty()
                    ? Set.of()
                    : new HashSet<>(favoriteMapper.selectFavoritedQuestionIds(userId, ids));

            List<QuestionBatchItemVO> list = new ArrayList<>(slice.size());
            for (SubjectQuestionIndexEntry entry : slice) {
                CachedQuestion cq = cachedMap.get(entry.getQuestionId());
                if (cq == null) {
                    continue;
                }
                QuestionVO vo = cq.toQuestionVO();
                vo.setIndex(entry.getIndex());
                list.add(toBatchItem(vo, latest.get(entry.getQuestionId()), favorited.contains(entry.getQuestionId())));
            }
            return PageVO.of(list, total, param.pageNum(), param.pageSize());
        }

        long total = questionMapper.countEnabledBySubject(subjectId);
        if (total == 0 || param.offset() >= total) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }
        List<QbQuestion> questions =
                questionMapper.selectEnabledStudyPage(subjectId, param.offset(), param.pageSize());
        if (questions.isEmpty()) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }
        List<Long> ids = questions.stream().map(QbQuestion::getId).toList();
        Map<Long, List<QbQuestionOption>> optMap = loadDisplayOptionsMap(ids);
        long watermark = resetWatermark(userId, subjectId);
        Map<Long, LatestAnswerRow> latest = LatestAnswers.byQuestionAfter(recordMapper, userId, ids, watermark);
        Set<Long> favorited = new HashSet<>(favoriteMapper.selectFavoritedQuestionIds(userId, ids));

        List<QuestionBatchItemVO> list = new ArrayList<>(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            QbQuestion q = questions.get(i);
            QuestionVO vo = masker.toQuestionVO(q, optMap.getOrDefault(q.getId(), List.of()));
            vo.setIndex((int) (param.offset() + i + 1));
            list.add(toBatchItem(vo, latest.get(q.getId()), favorited.contains(q.getId())));
        }
        return PageVO.of(list, total, param.pageNum(), param.pageSize());
    }

    @Override
    public PageVO<QuestionStudyVO> studyPage(Long userId, Long subjectId, Long pageNum, Long pageSize) {
        PracticePages.PageParam param = PracticePages.of(pageNum, pageSize);
        requireVisibleSubject(userId, subjectId);

        if (bankCache != null) {
            List<SubjectQuestionIndexEntry> all = bankCache.getSubjectIndex(subjectId);
            long total = all.size();
            if (total == 0 || param.offset() >= total) {
                return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
            }
            int from = (int) param.offset();
            int to = (int) Math.min(param.offset() + param.pageSize(), total);
            List<SubjectQuestionIndexEntry> slice = all.subList(from, to);
            List<Long> ids = slice.stream().map(SubjectQuestionIndexEntry::getQuestionId).toList();

            Map<Long, CachedQuestion> cachedMap = bankCache.getQuestionsInSubject(subjectId, ids);
            long watermark = resetWatermark(userId, subjectId);
            Map<Long, LatestAnswerRow> latest = LatestAnswers.byQuestionAfter(recordMapper, userId, ids, watermark);
            Set<Long> favorited = ids.isEmpty()
                    ? Set.of()
                    : new HashSet<>(favoriteMapper.selectFavoritedQuestionIds(userId, ids));

            List<QuestionStudyVO> list = new ArrayList<>(slice.size());
            for (SubjectQuestionIndexEntry entry : slice) {
                CachedQuestion cq = cachedMap.get(entry.getQuestionId());
                if (cq == null) {
                    continue;
                }
                QuestionStudyVO vo = cq.toStudyVO(
                        AnswerStatus.of(latest.get(entry.getQuestionId())),
                        favorited.contains(entry.getQuestionId()));
                vo.setIndex(entry.getIndex());
                list.add(vo);
            }
            return PageVO.of(list, total, param.pageNum(), param.pageSize());
        }

        long total = questionMapper.countEnabledBySubject(subjectId);
        if (total == 0 || param.offset() >= total) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }
        List<QbQuestion> questions =
                questionMapper.selectEnabledStudyPage(subjectId, param.offset(), param.pageSize());
        if (questions.isEmpty()) {
            return PageVO.of(List.of(), total, param.pageNum(), param.pageSize());
        }

        List<Long> ids = questions.stream().map(QbQuestion::getId).toList();
        Map<Long, List<QbQuestionOption>> optMap = loadDisplayOptionsMap(ids);
        long watermark = resetWatermark(userId, subjectId);
        Map<Long, LatestAnswerRow> latest = LatestAnswers.byQuestionAfter(recordMapper, userId, ids, watermark);
        Set<Long> favorited = new HashSet<>(favoriteMapper.selectFavoritedQuestionIds(userId, ids));

        List<QuestionStudyVO> list = new ArrayList<>(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            QbQuestion q = questions.get(i);
            QuestionVO base = masker.toQuestionVO(q, optMap.getOrDefault(q.getId(), List.of()));
            QuestionStudyVO vo = new QuestionStudyVO();
            vo.setIndex((int) (param.offset() + i + 1));
            vo.setQuestionId(base.getQuestionId());
            vo.setSubjectId(base.getSubjectId());
            vo.setType(base.getType());
            vo.setTypeName(base.getTypeName());
            vo.setTitle(base.getTitle());
            vo.setOptions(base.getOptions());
            vo.setAnswerJson(q.getAnswerJson() == null ? "" : q.getAnswerJson());
            vo.setAnalysis(q.getAnalysis() == null ? "" : q.getAnalysis());
            vo.setDifficulty(base.getDifficulty());
            vo.setTags(base.getTags());
            vo.setAnswerStatus(AnswerStatus.of(latest.get(q.getId())));
            vo.setFavorited(favorited.contains(q.getId()));
            list.add(vo);
        }
        return PageVO.of(list, total, param.pageNum(), param.pageSize());
    }

    @Override
    public QuestionCurrentVO current(Long userId, Long subjectId, Integer mode, Long questionId) {
        if (subjectId == null && questionId == null) {
            throw badRequest("subjectId 与 questionId 至少给一个");
        }
        if (subjectId != null && questionId != null) {
            throw badRequest("subjectId 与 questionId 只能给一个");
        }
        if (questionId != null) {
            if (bankCache != null) {
                CachedQuestion cached = bankCache.getQuestionById(questionId);
                if (cached != null) {
                    requireVisibleSubject(userId, cached.getSubjectId());
                    long watermark = resetWatermark(userId, cached.getSubjectId());
                    return buildCurrentFromCached(userId, cached, watermark);
                }
            }
            QbQuestion q = loadVisibleQuestionFromDb(userId, questionId);
            long watermark = resetWatermark(userId, q.getSubjectId());
            return buildCurrentFromDb(userId, q, watermark);
        }

        requireVisibleSubject(userId, subjectId);
        if (mode == null || (mode != 1 && mode != 3)) {
            throw badRequest("答题模式只能是 1顺序 或 3智能练习");
        }
        long watermark = resetWatermark(userId, subjectId);
        Long nextId = mode == 3 ? wrongMapper.selectSmartCandidateQuestionId(userId, subjectId) : null;
        if (nextId == null) {
            // 智能练习没有未掌握错题就退化成顺序，与"继续刷题"的直觉一致
            nextId = watermark > 0L
                    ? questionMapper.selectFirstUnansweredQuestionIdAfter(subjectId, userId, watermark)
                    : questionMapper.selectFirstUnansweredQuestionId(subjectId, userId);
        }
        if (nextId == null) {
            QuestionCurrentVO done = new QuestionCurrentVO();
            done.setFinished(true);
            return done;
        }
        // 外层已校验过 subjectId 可见性，不再重复校验科目
        if (bankCache != null) {
            CachedQuestion cached = bankCache.getQuestionInSubject(subjectId, nextId);
            if (cached != null) {
                return buildCurrentFromCached(userId, cached, watermark);
            }
        }
        return buildCurrentFromDb(userId, loadEnabledQuestionFromDb(nextId), watermark);
    }

    private List<QuestionItemVO> toItemsFromIndex(Long userId,
                                                  Long subjectId,
                                                  List<SubjectQuestionIndexEntry> slice) {
        List<Long> ids = slice.stream().map(SubjectQuestionIndexEntry::getQuestionId).toList();
        long watermark = resetWatermark(userId, subjectId);
        Map<Long, LatestAnswerRow> latest = LatestAnswers.byQuestionAfter(recordMapper, userId, ids, watermark);
        Set<Long> favorited = ids.isEmpty()
                ? Set.of()
                : new HashSet<>(favoriteMapper.selectFavoritedQuestionIds(userId, ids));

        List<QuestionItemVO> items = new ArrayList<>(slice.size());
        for (SubjectQuestionIndexEntry entry : slice) {
            QuestionItemVO item = new QuestionItemVO();
            item.setIndex(entry.getIndex());
            item.setQuestionId(entry.getQuestionId());
            item.setType(entry.getType());
            item.setDifficulty(entry.getDifficulty());
            item.setTags(entry.getTags() == null ? List.of() : List.copyOf(entry.getTags()));
            item.setAnswerStatus(AnswerStatus.of(latest.get(entry.getQuestionId())));
            item.setFavorited(favorited.contains(entry.getQuestionId()));
            items.add(item);
        }
        return items;
    }

    private List<QuestionItemVO> toItems(Long userId, Long subjectId, long offset, List<QuestionPageRow> rows) {
        List<Long> ids = rows.stream().map(QuestionPageRow::questionId).toList();
        long watermark = resetWatermark(userId, subjectId);
        Map<Long, LatestAnswerRow> latest = LatestAnswers.byQuestionAfter(recordMapper, userId, ids, watermark);
        Set<Long> favorited = ids.isEmpty()
                ? Set.of()
                : new HashSet<>(favoriteMapper.selectFavoritedQuestionIds(userId, ids));

        List<QuestionItemVO> items = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            QuestionPageRow row = rows.get(i);
            QuestionItemVO item = new QuestionItemVO();
            // 页内序号可直接算：本页顺序就是 (sort_order,id) 全序，offset 上限 1e8 落在 int 内
            item.setIndex((int) (offset + i + 1));
            item.setQuestionId(row.questionId());
            item.setType(row.type());
            item.setDifficulty(row.difficulty());
            item.setTags(PracticeMasker.parseTags(row.tagsJson()));
            item.setAnswerStatus(AnswerStatus.of(latest.get(row.questionId())));
            item.setFavorited(favorited.contains(row.questionId()));
            items.add(item);
        }
        return items;
    }

    private static QuestionBatchItemVO toBatchItem(QuestionVO vo, LatestAnswerRow latest, boolean favorited) {
        QuestionBatchItemVO item = new QuestionBatchItemVO();
        item.setQuestion(vo);
        item.setAnswerStatus(AnswerStatus.of(latest));
        item.setLastUserAnswerJson(latest == null ? null : latest.userAnswerJson());
        item.setPendingRecordId(AnswerStatus.selfJudgeable(latest) ? latest.recordId() : null);
        item.setFavorited(favorited);
        return item;
    }

    private Map<Long, List<QbQuestionOption>> loadDisplayOptionsMap(List<Long> ids) {
        Map<Long, List<QbQuestionOption>> optMap = new HashMap<>();
        List<QbQuestionOption> options = optionMapper.selectDisplayOptionsByQuestions(ids);
        if (options != null) {
            for (QbQuestionOption opt : options) {
                optMap.computeIfAbsent(opt.getQuestionId(), k -> new ArrayList<>()).add(opt);
            }
        }
        return optMap;
    }

    private void requireVisibleSubject(Long userId, Long subjectId) {
        if (bankCache != null) {
            bankCache.requireVisibleSubject(userId, subjectId);
            return;
        }
        SubjectGuards.requireVisible(subjectMapper, shareMapper, userId, subjectId);
    }

    private long resetWatermark(Long userId, Long subjectId) {
        if (resetMapper == null || userId == null || subjectId == null) {
            return 0L;
        }
        if (bankCache != null) {
            return bankCache.getResetWatermark(userId, subjectId, resetMapper);
        }
        Long wm = resetMapper.selectWatermark(userId, subjectId);
        return wm == null || wm < 0L ? 0L : wm;
    }

    /** 命中整科缓存的取题装配：经白名单投影为脱敏 QuestionVO，直接使用缓存内嵌的 index，零 COUNT(*) 子查询 */
    private QuestionCurrentVO buildCurrentFromCached(Long userId, CachedQuestion cached, long watermark) {
        QuestionVO vo = cached.toQuestionVO();
        LatestAnswerRow latest = LatestAnswers.byQuestionAfter(
                recordMapper, userId, List.of(cached.getQuestionId()), watermark)
                .get(cached.getQuestionId());
        return assembleCurrent(vo, latest);
    }

    /** 未注入缓存或回源兜底的取题装配 */
    private QuestionCurrentVO buildCurrentFromDb(Long userId, QbQuestion question, long watermark) {
        QuestionVO vo = masker.toQuestionVO(question, optionMapper.selectDisplayOptions(question.getId()));
        Long pos = LatestAnswers.positions(questionMapper, List.of(question.getId())).get(question.getId());
        vo.setIndex(pos == null ? null : pos.intValue());
        LatestAnswerRow latest = LatestAnswers.byQuestionAfter(
                recordMapper, userId, List.of(question.getId()), watermark)
                .get(question.getId());
        return assembleCurrent(vo, latest);
    }

    private static QuestionCurrentVO assembleCurrent(QuestionVO vo, LatestAnswerRow latest) {
        QuestionCurrentVO out = new QuestionCurrentVO();
        out.setQuestion(vo);
        out.setAnswerStatus(AnswerStatus.of(latest));
        out.setLastUserAnswerJson(latest == null ? null : latest.userAnswerJson());
        out.setPendingRecordId(AnswerStatus.selfJudgeable(latest) ? latest.recordId() : null);
        return out;
    }

    private QbQuestion loadVisibleQuestionFromDb(Long userId, Long questionId) {
        QbQuestion question = loadEnabledQuestionFromDb(questionId);
        requireVisibleSubject(userId, question.getSubjectId());
        return question;
    }

    private QbQuestion loadEnabledQuestionFromDb(Long questionId) {
        QbQuestion question = questionMapper.selectById(questionId);
        if (question == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "题目不存在");
        }
        if (question.getStatus() == null || question.getStatus() != 1) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "题目已下架");
        }
        return question;
    }

    private static PracticeException badRequest(String msg) {
        return new PracticeException(PracticeErrorCode.BAD_REQUEST, msg);
    }
}
