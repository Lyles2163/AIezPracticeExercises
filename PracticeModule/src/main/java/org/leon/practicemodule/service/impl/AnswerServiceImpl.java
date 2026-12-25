package org.leon.practicemodule.service.impl;

import org.leon.practicemodule.cache.CacheInvalidator;
import org.leon.practicemodule.cache.CachedQuestion;
import org.leon.practicemodule.cache.SubjectQuestionBankCache;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.leaderboard.service.RealtimeLeaderboardService;
import org.leon.practicemodule.mapper.QbQuestionMapper;
import org.leon.practicemodule.mapper.QbQuestionOptionMapper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.QbUserAnswerRecordMapper;
import org.leon.practicemodule.mapper.QbUserSubjectResetMapper;
import org.leon.practicemodule.mapper.QbUserSubjectStatMapper;
import org.leon.practicemodule.mapper.QbUserWrongMapper;
import org.leon.practicemodule.pojo.AnswerSubmitReq;
import org.leon.practicemodule.pojo.PracticeResetReq;
import org.leon.practicemodule.pojo.QbQuestion;
import org.leon.practicemodule.pojo.QbUserAnswerRecord;
import org.leon.practicemodule.pojo.QbUserSubjectStat;
import org.leon.practicemodule.pojo.QbUserWrong;
import org.leon.practicemodule.pojo.SelfJudgeReq;
import org.leon.practicemodule.pojo.vo.AnswerSubmitVO;
import org.leon.practicemodule.pojo.vo.PracticeResetVO;
import org.leon.practicemodule.pojo.vo.SelfJudgeVO;
import org.leon.practicemodule.pojo.vo.StatDeltaVO;
import org.leon.practicemodule.service.AnswerGrader;
import org.leon.practicemodule.service.AnswerService;
import org.leon.practicemodule.service.SubjectGuards;
import org.leon.practicemodule.share.mapper.ResourceShareMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 逐题作答的落库与联动，全部收在这一个类里：
 * 记录行 + 错题本 + 科目统计在一个本地事务内完成（单库，不加 @GlobalTransactional，spec 2.3）。
 * 累加口径（spec 7.1）：只有 answer_mode IN (1,3) 的作答进 qb_user_subject_stat，
 * mode=2（考试）在本接口直接 40000；段 5 的交卷自己落库、也不碰这张表。
 */
@Service
public class AnswerServiceImpl implements AnswerService {

    /** 简答"待自评"哨兵：is_correct 是有符号 tinyint，-1 不是"错"（段 2 裁定一） */
    static final int PENDING_SELF_JUDGE = -1;

    private final QbQuestionMapper questionMapper;
    private final QbQuestionOptionMapper optionMapper;
    private final QbUserAnswerRecordMapper recordMapper;
    private final QbUserWrongMapper wrongMapper;
    private final QbUserSubjectStatMapper statMapper;
    private final QbSubjectMapper subjectMapper;
    private final AnswerGrader grader;
    private final ResourceShareMapper shareMapper;
    private CacheInvalidator cacheInvalidator;
    private QbUserSubjectResetMapper resetMapper;
    private SubjectQuestionBankCache bankCache;
    private RealtimeLeaderboardService realtimeLeaderboardService;

    @Autowired(required = false)
    public void setCacheInvalidator(CacheInvalidator cacheInvalidator) {
        this.cacheInvalidator = cacheInvalidator;
    }

    @Autowired(required = false)
    public void setRealtimeLeaderboardService(RealtimeLeaderboardService realtimeLeaderboardService) {
        this.realtimeLeaderboardService = realtimeLeaderboardService;
    }

    @Autowired(required = false)
    public void setResetMapper(QbUserSubjectResetMapper resetMapper) {
        this.resetMapper = resetMapper;
    }

    @Autowired(required = false)
    public void setBankCache(SubjectQuestionBankCache bankCache) {
        this.bankCache = bankCache;
    }

    private void invalidateUserActivity(Long userId) {
        if (cacheInvalidator != null) {
            cacheInvalidator.onUserActivityChanged(userId);
        }
    }

    public AnswerServiceImpl(QbQuestionMapper questionMapper,
                             QbQuestionOptionMapper optionMapper,
                             QbUserAnswerRecordMapper recordMapper,
                             QbUserWrongMapper wrongMapper,
                             QbUserSubjectStatMapper statMapper,
                             QbSubjectMapper subjectMapper,
                             AnswerGrader grader) {
        this(questionMapper, optionMapper, recordMapper, wrongMapper, statMapper, subjectMapper, grader, null);
    }

    @Autowired
    public AnswerServiceImpl(QbQuestionMapper questionMapper,
                             QbQuestionOptionMapper optionMapper,
                             QbUserAnswerRecordMapper recordMapper,
                             QbUserWrongMapper wrongMapper,
                             QbUserSubjectStatMapper statMapper,
                             QbSubjectMapper subjectMapper,
                             AnswerGrader grader,
                             ResourceShareMapper shareMapper) {
        this.questionMapper = questionMapper;
        this.optionMapper = optionMapper;
        this.recordMapper = recordMapper;
        this.wrongMapper = wrongMapper;
        this.statMapper = statMapper;
        this.subjectMapper = subjectMapper;
        this.grader = grader;
        this.shareMapper = shareMapper;
    }

    @Override
    @Transactional
    public AnswerSubmitVO submit(Long userId, AnswerSubmitReq req) {
        validateSubmit(req);
        GradingTarget target = loadGradingTarget(userId, req.getQuestionId(), req.getSubjectId());

        AnswerGrader.GradeResult result = grader.grade(
                target.type(), target.answerJson(), req.getUserAnswerJson(), target.optionKeys());

        QbUserAnswerRecord record = new QbUserAnswerRecord();
        record.setUserId(userId);
        record.setSubjectId(target.subjectId());
        record.setQuestionId(target.questionId());
        record.setUserAnswerJson(req.getUserAnswerJson());
        record.setIsCorrect(result.needSelfJudge() ? PENDING_SELF_JUDGE : (result.correct() ? 1 : 0));
        record.setDurationMs(req.getDurationMs());
        record.setAnswerMode(req.getMode());
        recordMapper.insert(record);

        if (!result.needSelfJudge()) {
            applyOutcome(userId, target.subjectId(), target.questionId(), result.correct());
        }

        Outcome outcome = readOutcome(userId, target.subjectId(), target.questionId());
        AnswerSubmitVO vo = new AnswerSubmitVO();
        vo.setRecordId(record.getId());
        vo.setIsCorrect(result.needSelfJudge() ? null : result.correct());
        vo.setCorrectAnswerJson(target.answerJson());
        vo.setAnalysis(target.analysis());
        vo.setNeedSelfJudge(result.needSelfJudge());
        vo.setStatDelta(outcome.statDelta());
        vo.setWrongCount(outcome.wrongCount());
        vo.setWrongMastered(outcome.wrongMastered());
        invalidateUserActivity(userId);
        if (realtimeLeaderboardService != null) {
            realtimeLeaderboardService.recordPractice(
                    userId, 1L, RealtimeLeaderboardService.effectiveQuestionSeconds(req.getDurationMs()));
        }
        return vo;
    }

    @Override
    @Transactional
    public SelfJudgeVO selfJudge(Long userId, SelfJudgeReq req) {
        if (req.getRecordId() == null || req.getQuestionId() == null
                || req.getSubjectId() == null || req.getIsCorrect() == null) {
            throw badRequest("请求参数不合法");
        }
        QbUserAnswerRecord record = recordMapper.selectById(req.getRecordId());
        if (record == null) {
            throw notFound("作答记录不存在");
        }
        if (!userId.equals(record.getUserId())) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "无权操作该作答");
        }
        Integer answerMode = record.getAnswerMode();
        if (answerMode == null || (answerMode != 1 && answerMode != 3)) {
            // 段 5 若把考试简答也落成 -1，这里不让它绕开 7.1 把整卷写进科目统计
            throw badRequest("仅逐题练习作答支持自评");
        }
        if (!record.getQuestionId().equals(req.getQuestionId())) {
            throw badRequest("记录与题目不匹配");
        }
        if (!record.getSubjectId().equals(req.getSubjectId())) {
            throw badRequest("记录与科目不匹配");
        }
        Integer questionType = null;
        if (bankCache != null) {
            CachedQuestion cached = bankCache.getQuestionInSubject(record.getSubjectId(), req.getQuestionId());
            if (cached != null) {
                questionType = cached.getType();
            }
        }
        if (questionType == null) {
            QbQuestion question = questionMapper.selectById(req.getQuestionId());
            if (question == null) {
                throw notFound("题目不存在");
            }
            questionType = question.getType();
        }
        if (questionType == null || questionType != 5) {
            throw badRequest("仅简答题支持自评");
        }

        int judged = recordMapper.judgeIfPending(req.getRecordId(), userId, req.getIsCorrect() ? 1 : 0);
        if (judged == 0) {
            // 条件更新是幂等闸门：并发或重试只有第一次生效，统计与错题本不会被重复计数
            throw new PracticeException(PracticeErrorCode.CONFLICT, "该记录已完成自评");
        }
        applyOutcome(userId, record.getSubjectId(), record.getQuestionId(), req.getIsCorrect());
        SelfJudgeVO vo = new SelfJudgeVO();
        vo.setStatDelta(readOutcome(userId, record.getSubjectId(), record.getQuestionId()).statDelta());
        invalidateUserActivity(userId);
        return vo;
    }

    @Override
    @Transactional
    public PracticeResetVO resetSubjectProgress(Long userId, PracticeResetReq req) {
        if (req == null || req.getSubjectId() == null || req.getSubjectId() <= 0) {
            throw badRequest("请求参数不合法");
        }
        Long subjectId = req.getSubjectId();
        if (bankCache != null) {
            bankCache.requireVisibleSubject(userId, subjectId);
        } else {
            SubjectGuards.requireVisible(subjectMapper, shareMapper, userId, subjectId);
        }
        if (resetMapper == null) {
            throw new IllegalStateException("刷题进度重置组件未就绪");
        }

        Long rawMaxId = recordMapper.selectMaxIdByUserAndSubject(userId, subjectId);
        long maxId = rawMaxId == null ? 0L : Math.max(0L, rawMaxId);
        resetMapper.upsertWatermark(userId, subjectId, maxId);
        statMapper.resetSubjectStat(userId, subjectId);

        QbUserSubjectResetMapper.SubjectResetRow row = resetMapper.selectResetRow(userId, subjectId);
        long finalWatermark = (row != null && row.resetAfterRecordId() != null)
                ? row.resetAfterRecordId() : maxId;
        int resetCount = (row != null && row.resetCount() != null)
                ? row.resetCount() : 1;

        StatDeltaVO zero = new StatDeltaVO();
        zero.setTotal(0);
        zero.setCorrect(0);
        zero.setWrong(0);
        zero.setAccuracy(0.0);

        PracticeResetVO vo = new PracticeResetVO();
        vo.setSubjectId(subjectId);
        vo.setResetAfterRecordId(finalWatermark);
        vo.setResetCount(resetCount);
        vo.setStatDelta(zero);

        if (cacheInvalidator != null) {
            cacheInvalidator.onUserSubjectReset(userId, subjectId);
        }
        invalidateUserActivity(userId);
        return vo;
    }

    /** 联动：错题本 upsert + 统计累加。简答待自评时调用方跳过本方法 */
    void applyOutcome(Long userId, Long subjectId, Long questionId, boolean correct) {
        if (correct) {
            wrongMapper.masterIfUnmastered(userId, questionId);
        } else {
            wrongMapper.upsertWrong(userId, subjectId, questionId);
        }
        statMapper.upsertAccumulate(userId, subjectId, correct ? 1 : 0, correct ? 0 : 1);
    }

    /**
     * 读回错题与统计的当前状态组装响应。
     * 不靠内存推算：本事务 upsert 过的行有 X 锁到提交，读回即绝对值；
     * 没写过的行（简答待自评那条路径）读到的是本事务快照下的值，可能偏小但不会偏大。
     */
    Outcome readOutcome(Long userId, Long subjectId, Long questionId) {
        QbUserWrong wrong = wrongMapper.selectByUserAndQuestion(userId, questionId);
        QbUserSubjectStat stat = statMapper.selectByUserAndSubject(userId, subjectId);
        StatDeltaVO delta = new StatDeltaVO();
        delta.setTotal(stat == null ? 0 : nz(stat.getTotalCount()));
        delta.setCorrect(stat == null ? 0 : nz(stat.getCorrectCount()));
        delta.setWrong(stat == null ? 0 : nz(stat.getWrongCount()));
        delta.setAccuracy(SubjectServiceImpl.accuracy(delta.getCorrect(), delta.getTotal()));
        return new Outcome(
                wrong == null ? 0 : nz(wrong.getWrongCount()),
                wrong != null && wrong.getStatus() != null && wrong.getStatus() == 2,
                delta);
    }

    private void validateSubmit(AnswerSubmitReq req) {
        if (req.getSubjectId() == null || req.getQuestionId() == null) {
            throw badRequest("请求参数不合法");
        }
        if (req.getMode() == null || (req.getMode() != 1 && req.getMode() != 3)) {
            throw badRequest("答题模式只能是 1刷题 或 3智能练习");
        }
        if (!StringUtils.hasText(req.getUserAnswerJson())) {
            throw badRequest("答案不能为空");
        }
        if (req.getDurationMs() != null && req.getDurationMs() < 0) {
            throw badRequest("单题用时不能为负");
        }
    }

    /**
     * 优先从整科 Redis Hash 获取判分所需字段（零 qb_question / qb_subject / qb_question_option SELECT）；
     * 未命中时回源 DB 并按既有顺序给出 404/409/400/403 精确错误码。
     */
    private GradingTarget loadGradingTarget(Long userId, Long questionId, Long subjectId) {
        if (bankCache != null) {
            CachedQuestion cached = bankCache.getQuestionInSubject(subjectId, questionId);
            if (cached != null) {
                bankCache.requireVisibleSubject(userId, subjectId);
                List<String> keys = cached.getType() != null && cached.getType() == 1
                        ? cached.optionKeys()
                        : List.of();
                return new GradingTarget(cached.getQuestionId(), cached.getSubjectId(),
                        cached.getType(), cached.getAnswerJson(), cached.getAnalysis(), keys);
            }
        }
        QbQuestion question = loadEnabledQuestion(userId, questionId, subjectId);
        List<String> optionKeys = question.getType() == 1
                ? optionMapper.selectOptionKeys(question.getId())
                : List.of();
        return new GradingTarget(question.getId(), question.getSubjectId(),
                question.getType(), question.getAnswerJson(), question.getAnalysis(), optionKeys);
    }

    private QbQuestion loadEnabledQuestion(Long userId, Long questionId, Long subjectId) {
        QbQuestion question = questionMapper.selectById(questionId);
        if (question == null) {
            throw notFound("题目不存在");
        }
        if (question.getStatus() == null || question.getStatus() != 1) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "题目已下架");
        }
        if (!question.getSubjectId().equals(subjectId)) {
            throw badRequest("题目不属于该科目");
        }
        if (bankCache != null) {
            bankCache.requireVisibleSubject(userId, question.getSubjectId());
        } else {
            SubjectGuards.requireVisible(subjectMapper, shareMapper, userId, question.getSubjectId());
        }
        return question;
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }

    private static PracticeException badRequest(String msg) {
        return new PracticeException(PracticeErrorCode.BAD_REQUEST, msg);
    }

    private static PracticeException notFound(String msg) {
        return new PracticeException(PracticeErrorCode.NOT_FOUND, msg);
    }

    /** 判分输入中间视图，屏蔽缓存与回源 DB 两种来源的差异 */
    record GradingTarget(Long questionId, Long subjectId, Integer type,
                         String answerJson, String analysis, List<String> optionKeys) {
    }

    /** 响应组装的中间结果，不用 VO 兼职内部结构 */
    record Outcome(Integer wrongCount, boolean wrongMastered, StatDeltaVO statDelta) {
    }
}