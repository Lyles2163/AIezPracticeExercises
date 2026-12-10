package org.leon.practicemodule.community.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.leon.practicemodule.community.mapper.CmAssignmentMapper;
import org.leon.practicemodule.community.mapper.CmAssignmentQuestionMapper;
import org.leon.practicemodule.community.mapper.CmAssignmentSubmissionMapper;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.pojo.CmAssignment;
import org.leon.practicemodule.community.pojo.CmAssignmentQuestion;
import org.leon.practicemodule.community.pojo.CmAssignmentSubmission;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.mapper.QbQuestionMapper;
import org.leon.practicemodule.mapper.QbQuestionOptionMapper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.QbUserAnswerRecordMapper;
import org.leon.practicemodule.pojo.QbQuestion;
import org.leon.practicemodule.pojo.QbQuestionOption;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.pojo.QbUserAnswerRecord;
import org.leon.practicemodule.service.AnswerGrader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 班级习题任务服务：老师选题/自定义出题发布练习，同学作答即时判分并同步刷题记录。
 */
@Service
public class CommunityAssignmentService {

    private static final int MAX_QUESTIONS_PER_ASSIGNMENT = 50;
    private static final TypeReference<List<CommunityVOs.QuestionOptionVO>> OPTIONS_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<StoredAnswerItem>> STORED_ANSWERS_TYPE = new TypeReference<>() {};

    record StoredAnswerItem(
            Long questionId,
            String userAnswerJson,
            Boolean isCorrect,
            boolean needSelfJudge,
            int earnedScore
    ) {
    }

    private final CmAssignmentMapper assignmentMapper;
    private final CmAssignmentQuestionMapper questionMapper;
    private final CmAssignmentSubmissionMapper submissionMapper;
    private final CmClassMemberMapper memberMapper;
    private final QbSubjectMapper subjectMapper;
    private final QbQuestionMapper qbQuestionMapper;
    private final QbQuestionOptionMapper qbOptionMapper;
    private final QbUserAnswerRecordMapper answerRecordMapper;
    private final AnswerGrader grader;
    private final CommunityUserHelper userHelper;

    public CommunityAssignmentService(CmAssignmentMapper assignmentMapper,
                                      CmAssignmentQuestionMapper questionMapper,
                                      CmAssignmentSubmissionMapper submissionMapper,
                                      CmClassMemberMapper memberMapper,
                                      QbSubjectMapper subjectMapper,
                                      QbQuestionMapper qbQuestionMapper,
                                      QbQuestionOptionMapper qbOptionMapper,
                                      QbUserAnswerRecordMapper answerRecordMapper,
                                      AnswerGrader grader,
                                      CommunityUserHelper userHelper) {
        this.assignmentMapper = assignmentMapper;
        this.questionMapper = questionMapper;
        this.submissionMapper = submissionMapper;
        this.memberMapper = memberMapper;
        this.subjectMapper = subjectMapper;
        this.qbQuestionMapper = qbQuestionMapper;
        this.qbOptionMapper = qbOptionMapper;
        this.answerRecordMapper = answerRecordMapper;
        this.grader = grader;
        this.userHelper = userHelper;
    }

    /** 供老师发布班级练习时，从公共/本人可见题库里检索并勾选题目。 */
    public List<CommunityVOs.QuestionBankPickVO> searchQuestionBank(Long userId,
                                                                    Long subjectId,
                                                                    String keyword,
                                                                    Integer limit) {
        int lim = limit == null ? 30 : Math.max(1, Math.min(limit, 80));
        List<QbSubject> visibleSubjects = subjectMapper.selectVisibleEnabledSubjects(userId);
        if (visibleSubjects == null || visibleSubjects.isEmpty()) {
            return List.of();
        }
        Map<Long, String> subjectNames = new HashMap<>();
        for (QbSubject s : visibleSubjects) {
            subjectNames.put(s.getId(), s.getName());
        }

        List<Long> allowedSubjectIds;
        if (subjectId != null) {
            if (!subjectNames.containsKey(subjectId)) {
                return List.of();
            }
            allowedSubjectIds = List.of(subjectId);
        } else {
            allowedSubjectIds = new ArrayList<>(subjectNames.keySet());
        }

        LambdaQueryWrapper<QbQuestion> qw = new LambdaQueryWrapper<QbQuestion>()
                .in(QbQuestion::getSubjectId, allowedSubjectIds)
                .eq(QbQuestion::getStatus, 1)
                .orderByAsc(QbQuestion::getSortOrder)
                .orderByDesc(QbQuestion::getId)
                .last("LIMIT " + lim);
        if (keyword != null && !keyword.trim().isEmpty()) {
            qw.like(QbQuestion::getTitle, keyword.trim());
        }
        List<QbQuestion> questions = qbQuestionMapper.selectList(qw);
        if (questions == null || questions.isEmpty()) {
            return List.of();
        }

        List<CommunityVOs.QuestionBankPickVO> out = new ArrayList<>(questions.size());
        for (QbQuestion q : questions) {
            List<QbQuestionOption> opts = (q.getType() != null && (q.getType() == 1 || q.getType() == 2))
                    ? qbOptionMapper.selectDisplayOptions(q.getId())
                    : List.of();
            List<CommunityVOs.QuestionOptionVO> optVOs = opts == null
                    ? List.of()
                    : opts.stream().map(o -> new CommunityVOs.QuestionOptionVO(o.getOptionKey(), o.getContent())).toList();
            out.add(new CommunityVOs.QuestionBankPickVO(
                    q.getId(),
                    q.getSubjectId(),
                    subjectNames.getOrDefault(q.getSubjectId(), "通用科目"),
                    q.getType() == null ? 1 : q.getType(),
                    q.getTitle(),
                    q.getDifficulty() == null ? 2 : q.getDifficulty(),
                    optVOs
            ));
        }
        return out;
    }

    public List<CommunityVOs.AssignmentSummaryVO> listClassAssignments(Long userId, Long classId) {
        userHelper.requireMember(classId, userId);
        List<CmAssignment> list = assignmentMapper.selectByClass(classId);
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        List<CmClassMember> members = memberMapper.selectByClass(classId);
        int memberCount = members == null ? 0 : members.size();
        return toSummaries(list, userId, memberCount);
    }

    @Transactional
    public CommunityVOs.AssignmentSummaryVO publishAssignment(Long userId,
                                                            Long classId,
                                                            CommunityRequests.CreateAssignmentReq req) {
        userHelper.requireTeacher(classId, userId);
        if (req == null || req.title() == null || req.title().trim().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请填写练习标题");
        }
        String title = req.title().trim();
        if (title.length() > 120) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "练习标题最多 120 字");
        }
        String desc = req.description() == null ? null : req.description().trim();
        if (desc != null && desc.length() > 500) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "练习说明最多 500 字");
        }

        List<Long> bankIds = req.questionIds() == null ? List.of() : req.questionIds().stream()
                .filter(id -> id != null && id > 0)
                .distinct()
                .toList();
        List<CommunityRequests.CustomQuestionInput> customList = req.customQuestions() == null
                ? List.of()
                : req.customQuestions();

        int total = bankIds.size() + customList.size();
        if (total == 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请至少从题库选择 1 道题或添加 1 道自定义习题");
        }
        if (total > MAX_QUESTIONS_PER_ASSIGNMENT) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "单次练习最多包含 " + MAX_QUESTIONS_PER_ASSIGNMENT + " 道题");
        }

        List<CmAssignmentQuestion> prepared = new ArrayList<>(total);
        int sortNo = 1;

        // 1. 装载从题库选择的题目
        if (!bankIds.isEmpty()) {
            List<QbSubject> visibleSubjects = subjectMapper.selectVisibleEnabledSubjects(userId);
            Set<Long> visibleSubjectIds = new LinkedHashSet<>();
            if (visibleSubjects != null) {
                for (QbSubject s : visibleSubjects) visibleSubjectIds.add(s.getId());
            }
            for (Long qid : bankIds) {
                QbQuestion q = qbQuestionMapper.selectById(qid);
                if (q == null || q.getStatus() == null || q.getStatus() != 1
                        || !visibleSubjectIds.contains(q.getSubjectId())) {
                    throw new PracticeException(PracticeErrorCode.NOT_FOUND, "题库题目 #" + qid + " 不存在或无权限引用");
                }
                List<QbQuestionOption> opts = (q.getType() != null && (q.getType() == 1 || q.getType() == 2))
                        ? qbOptionMapper.selectDisplayOptions(q.getId())
                        : List.of();
                List<CommunityVOs.QuestionOptionVO> optVOs = opts == null
                        ? List.of()
                        : opts.stream().map(o -> new CommunityVOs.QuestionOptionVO(o.getOptionKey(), o.getContent())).toList();

                CmAssignmentQuestion aq = new CmAssignmentQuestion();
                aq.setSourceQuestionId(q.getId());
                aq.setType(q.getType() == null ? 1 : q.getType());
                aq.setTitle(q.getTitle());
                aq.setOptionsJson(optVOs.isEmpty() ? null : CommunityUserHelper.toJson(optVOs));
                aq.setAnswerJson(q.getAnswerJson());
                aq.setAnalysis(q.getAnalysis());
                aq.setDifficulty(q.getDifficulty() == null ? 2 : q.getDifficulty());
                aq.setScore(10);
                aq.setSortOrder(sortNo++);
                prepared.add(aq);
            }
        }

        // 2. 装载老师现场自定义出题并校验答案格式
        for (CommunityRequests.CustomQuestionInput item : customList) {
            prepared.add(buildCustomQuestion(item, sortNo++));
        }

        Long subjectId = req.subjectId();
        String subjectName = subjectId == null ? null : subjectMapper.selectNameById(subjectId);

        CmAssignment assign = new CmAssignment();
        assign.setClassId(classId);
        assign.setTeacherId(userId);
        assign.setTitle(title);
        assign.setDescription(desc == null || desc.isEmpty() ? null : desc);
        assign.setSubjectId(subjectId);
        assign.setSubjectName(subjectName);
        assign.setDeadlineAt(req.deadlineAt() == null ? null : new Date(req.deadlineAt()));
        assign.setStatus("PUBLISHED");
        assign.setQuestionCount(prepared.size());
        assign.setCreatedAt(new Date());
        assign.setUpdatedAt(new Date());
        assignmentMapper.insert(assign);

        for (CmAssignmentQuestion aq : prepared) {
            aq.setAssignmentId(assign.getId());
            questionMapper.insert(aq);
        }

        List<CmClassMember> members = memberMapper.selectByClass(classId);
        int memberCount = members == null ? 0 : members.size();
        return toSummaries(List.of(assign), userId, memberCount).get(0);
    }

    public CommunityVOs.AssignmentDetailVO getAssignmentDetail(Long userId, Long assignmentId) {
        CmAssignment assign = requireAssignment(assignmentId);
        CmClassMember member = userHelper.requireMember(assign.getClassId(), userId);
        boolean canManage = CommunityUserHelper.ROLE_TEACHER.equalsIgnoreCase(member.getRole())
                || userHelper.isSystemAdmin(userId);

        List<CmAssignmentQuestion> questions = questionMapper.selectByAssignment(assignmentId);
        if (questions == null) questions = List.of();

        CmAssignmentSubmission mySub = submissionMapper.selectOne(assignmentId, userId);
        boolean revealAnswer = canManage || mySub != null || "CLOSED".equalsIgnoreCase(assign.getStatus());

        Map<Long, StoredAnswerItem> myAnsByQid = new HashMap<>();
        if (mySub != null) {
            List<StoredAnswerItem> items = CommunityUserHelper.fromJson(
                    mySub.getAnswersJson(), STORED_ANSWERS_TYPE, List.of());
            for (StoredAnswerItem item : items) {
                if (item.questionId() != null) myAnsByQid.put(item.questionId(), item);
            }
        }

        List<CommunityVOs.AssignmentQuestionVO> qVOs = new ArrayList<>(questions.size());
        for (CmAssignmentQuestion q : questions) {
            List<CommunityVOs.QuestionOptionVO> opts = CommunityUserHelper.fromJson(
                    q.getOptionsJson(), OPTIONS_TYPE, List.of());
            StoredAnswerItem myAns = myAnsByQid.get(q.getId());
            qVOs.add(new CommunityVOs.AssignmentQuestionVO(
                    q.getId(),
                    q.getSourceQuestionId(),
                    q.getType() == null ? 1 : q.getType(),
                    q.getTitle(),
                    opts,
                    q.getDifficulty() == null ? 2 : q.getDifficulty(),
                    q.getScore() == null ? 10 : q.getScore(),
                    q.getSortOrder() == null ? 1 : q.getSortOrder(),
                    revealAnswer ? q.getAnswerJson() : null,
                    revealAnswer ? q.getAnalysis() : null,
                    myAns == null ? null : myAns.userAnswerJson(),
                    myAns == null ? null : myAns.isCorrect(),
                    myAns == null ? null : myAns.needSelfJudge(),
                    myAns == null ? null : myAns.earnedScore()
            ));
        }

        List<CommunityVOs.AssignmentSubmissionRowVO> subRows = List.of();
        if (canManage) {
            List<CmAssignmentSubmission> allSubs = submissionMapper.selectByAssignment(assignmentId);
            if (allSubs != null && !allSubs.isEmpty()) {
                List<Long> uids = allSubs.stream().map(CmAssignmentSubmission::getUserId).distinct().toList();
                Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(uids);
                subRows = new ArrayList<>(allSubs.size());
                for (CmAssignmentSubmission s : allSubs) {
                    CommunityVOs.UserBriefVO b = briefs.getOrDefault(
                            s.getUserId(), CommunityUserHelper.fallbackBrief(s.getUserId()));
                    int totalQ = s.getTotalQuestions() == null ? 0 : s.getTotalQuestions();
                    int correctQ = s.getCorrectCount() == null ? 0 : s.getCorrectCount();
                    subRows.add(new CommunityVOs.AssignmentSubmissionRowVO(
                            s.getUserId(),
                            b.displayName(),
                            b.avatarUrl(),
                            correctQ,
                            totalQ,
                            s.getEarnedScore() == null ? 0 : s.getEarnedScore(),
                            s.getMaxScore() == null ? 0 : s.getMaxScore(),
                            CommunityUserHelper.accuracy(correctQ, totalQ),
                            s.getDurationSeconds() == null ? 0 : s.getDurationSeconds(),
                            CommunityUserHelper.toMillis(s.getSubmittedAt())
                    ));
                }
            }
        }

        List<CmClassMember> members = memberMapper.selectByClass(assign.getClassId());
        int memberCount = members == null ? 0 : members.size();
        CommunityVOs.AssignmentSummaryVO summary = toSummaries(List.of(assign), userId, memberCount).get(0);
        return new CommunityVOs.AssignmentDetailVO(summary, canManage, qVOs, subRows);
    }

    @Transactional
    public CommunityVOs.SubmitAssignmentVO submitAssignment(Long userId,
                                                            Long assignmentId,
                                                            CommunityRequests.SubmitAssignmentReq req) {
        CmAssignment assign = requireAssignment(assignmentId);
        userHelper.requireMember(assign.getClassId(), userId);
        if ("CLOSED".equalsIgnoreCase(assign.getStatus())) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "该练习已截止关闭，无法继续提交");
        }
        if (req == null || req.answers() == null || req.answers().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请先作答后再提交");
        }

        List<CmAssignmentQuestion> questions = questionMapper.selectByAssignment(assignmentId);
        if (questions == null || questions.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "该练习没有可作答的题目");
        }

        Map<Long, String> submittedByQid = new LinkedHashMap<>();
        for (CommunityRequests.AnswerEntryInput entry : req.answers()) {
            if (entry != null && entry.questionId() != null) {
                submittedByQid.put(entry.questionId(), entry.userAnswerJson());
            }
        }

        int durationSec = req.durationSeconds() == null
                ? Math.max(15, questions.size() * 20)
                : Math.max(1, Math.min(req.durationSeconds(), 4 * 3600));

        int correctCount = 0;
        int earnedScore = 0;
        int maxScore = 0;
        int syncedQbCount = 0;
        int perQuestionMs = Math.max(1000, Math.round(durationSec * 1000.0f / questions.size()));

        List<StoredAnswerItem> stored = new ArrayList<>(questions.size());
        List<CommunityVOs.GradedQuestionVO> graded = new ArrayList<>(questions.size());

        for (CmAssignmentQuestion q : questions) {
            int qScore = q.getScore() == null ? 10 : q.getScore();
            maxScore += qScore;
            String userAns = submittedByQid.get(q.getId());
            if (userAns == null || userAns.isBlank()) {
                stored.add(new StoredAnswerItem(q.getId(), null, false, false, 0));
                graded.add(new CommunityVOs.GradedQuestionVO(
                        q.getId(), null, q.getAnswerJson(), q.getAnalysis(), false, false, 0, qScore));
                continue;
            }

            List<CommunityVOs.QuestionOptionVO> opts = CommunityUserHelper.fromJson(
                    q.getOptionsJson(), OPTIONS_TYPE, List.of());
            List<String> optionKeys = opts.stream().map(CommunityVOs.QuestionOptionVO::optionKey).toList();

            AnswerGrader.GradeResult res = grader.grade(
                    q.getType() == null ? 1 : q.getType(),
                    q.getAnswerJson(),
                    userAns,
                    optionKeys
            );
            int qEarned = res.needSelfJudge() ? qScore : (res.correct() ? qScore : 0);
            if (!res.needSelfJudge() && res.correct()) {
                correctCount++;
            } else if (res.needSelfJudge()) {
                // 简答题已提交作答，按完成计入参考得分
                correctCount++;
            }
            earnedScore += qEarned;

            stored.add(new StoredAnswerItem(
                    q.getId(),
                    userAns,
                    res.needSelfJudge() ? null : res.correct(),
                    res.needSelfJudge(),
                    qEarned
            ));
            graded.add(new CommunityVOs.GradedQuestionVO(
                    q.getId(),
                    userAns,
                    q.getAnswerJson(),
                    q.getAnalysis(),
                    res.needSelfJudge() ? null : res.correct(),
                    res.needSelfJudge(),
                    qEarned,
                    qScore
            ));

            // 若来源于题库原题，同步写入 qb_user_answer_record，让个人热力图与班级刷题时长自动累加
            if (q.getSourceQuestionId() != null) {
                QbQuestion qbQ = qbQuestionMapper.selectById(q.getSourceQuestionId());
                if (qbQ != null && qbQ.getSubjectId() != null) {
                    QbUserAnswerRecord rec = new QbUserAnswerRecord();
                    rec.setUserId(userId);
                    rec.setSubjectId(qbQ.getSubjectId());
                    rec.setQuestionId(qbQ.getId());
                    rec.setUserAnswerJson(userAns);
                    rec.setIsCorrect(res.needSelfJudge() ? -1 : (res.correct() ? 1 : 0));
                    rec.setDurationMs(perQuestionMs);
                    rec.setAnswerMode(1);
                    answerRecordMapper.insert(rec);
                    syncedQbCount++;
                }
            }
        }

        int extraDurationSec = questions.size() == 0
                ? 0
                : (int) Math.round(durationSec * ((double) (questions.size() - syncedQbCount) / questions.size()));

        CmAssignmentSubmission existing = submissionMapper.selectOne(assignmentId, userId);
        if (existing == null) {
            CmAssignmentSubmission sub = new CmAssignmentSubmission();
            sub.setAssignmentId(assignmentId);
            sub.setClassId(assign.getClassId());
            sub.setUserId(userId);
            sub.setAnswersJson(CommunityUserHelper.toJson(stored));
            sub.setTotalQuestions(questions.size());
            sub.setCorrectCount(correctCount);
            sub.setEarnedScore(earnedScore);
            sub.setMaxScore(maxScore);
            sub.setDurationSeconds(durationSec);
            sub.setExtraDurationSeconds(extraDurationSec);
            sub.setSubmittedAt(new Date());
            submissionMapper.insert(sub);
        } else {
            existing.setAnswersJson(CommunityUserHelper.toJson(stored));
            existing.setTotalQuestions(questions.size());
            existing.setCorrectCount(correctCount);
            existing.setEarnedScore(earnedScore);
            existing.setMaxScore(maxScore);
            existing.setDurationSeconds((existing.getDurationSeconds() == null ? 0 : existing.getDurationSeconds()) + durationSec);
            existing.setExtraDurationSeconds((existing.getExtraDurationSeconds() == null ? 0 : existing.getExtraDurationSeconds()) + extraDurationSec);
            existing.setSubmittedAt(new Date());
            submissionMapper.updateById(existing);
        }

        return new CommunityVOs.SubmitAssignmentVO(
                assignmentId,
                questions.size(),
                correctCount,
                earnedScore,
                maxScore,
                CommunityUserHelper.accuracy(correctCount, questions.size()),
                durationSec,
                graded
        );
    }

    @Transactional
    public void updateAssignmentStatus(Long userId, Long assignmentId, CommunityRequests.UpdateAssignmentStatusReq req) {
        CmAssignment assign = requireAssignment(assignmentId);
        userHelper.requireTeacher(assign.getClassId(), userId);
        if (req == null || req.status() == null) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请指定目标状态");
        }
        String status = req.status().trim().toUpperCase(Locale.ROOT);
        if (!"PUBLISHED".equals(status) && !"CLOSED".equals(status)) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "状态仅支持 PUBLISHED 或 CLOSED");
        }
        assignmentMapper.updateStatus(assignmentId, status);
    }

    @Transactional
    public void deleteAssignment(Long userId, Long assignmentId) {
        CmAssignment assign = requireAssignment(assignmentId);
        userHelper.requireTeacher(assign.getClassId(), userId);
        submissionMapper.deleteByAssignment(assignmentId);
        questionMapper.deleteByAssignment(assignmentId);
        assignmentMapper.deleteById(assignmentId);
    }

    private CmAssignment requireAssignment(Long assignmentId) {
        if (assignmentId == null || assignmentId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "练习ID不合法");
        }
        CmAssignment assign = assignmentMapper.selectById(assignmentId);
        if (assign == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "班级练习不存在");
        }
        return assign;
    }

    private CmAssignmentQuestion buildCustomQuestion(CommunityRequests.CustomQuestionInput item, int sortOrder) {
        if (item == null || item.title() == null || item.title().trim().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "自定义习题题干不能为空");
        }
        int type = item.type() == null ? 1 : item.type();
        if (type < 1 || type > 5) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "题型仅支持 1~5（单选/多选/判断/填空/简答）");
        }
        if (item.answerJson() == null || item.answerJson().isBlank()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请为第 " + sortOrder + " 题设置标准答案");
        }

        List<CommunityVOs.QuestionOptionVO> optVOs = List.of();
        List<String> optionKeys = List.of();
        if (type == 1 || type == 2) {
            if (item.options() == null || item.options().size() < 2) {
                throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "选择题至少需要 2 个选项");
            }
            List<CommunityVOs.QuestionOptionVO> cleaned = new ArrayList<>();
            List<String> keys = new ArrayList<>();
            for (CommunityRequests.OptionInput opt : item.options()) {
                if (opt == null || opt.optionKey() == null || opt.optionKey().isBlank()
                        || opt.content() == null || opt.content().isBlank()) {
                    throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "选择题选项键和内容不能为空");
                }
                String k = opt.optionKey().trim().toUpperCase(Locale.ROOT);
                cleaned.add(new CommunityVOs.QuestionOptionVO(k, opt.content().trim()));
                keys.add(k);
            }
            optVOs = cleaned;
            optionKeys = keys;
        }

        // 用 AnswerGrader 反向自检标准答案格式，防止不合法 JSON 入库
        grader.grade(type, item.answerJson(), item.answerJson(), optionKeys);

        int difficulty = item.difficulty() == null ? 2 : Math.max(1, Math.min(3, item.difficulty()));
        int score = item.score() == null ? 10 : Math.max(1, Math.min(100, item.score()));

        CmAssignmentQuestion aq = new CmAssignmentQuestion();
        aq.setSourceQuestionId(null);
        aq.setType(type);
        aq.setTitle(item.title().trim());
        aq.setOptionsJson(optVOs.isEmpty() ? null : CommunityUserHelper.toJson(optVOs));
        aq.setAnswerJson(item.answerJson().trim());
        aq.setAnalysis(item.analysis() == null || item.analysis().isBlank() ? null : item.analysis().trim());
        aq.setDifficulty(difficulty);
        aq.setScore(score);
        aq.setSortOrder(sortOrder);
        return aq;
    }

    private List<CommunityVOs.AssignmentSummaryVO> toSummaries(List<CmAssignment> list, Long userId, int memberCount) {
        if (list == null || list.isEmpty()) return List.of();

        List<Long> ids = list.stream().map(CmAssignment::getId).toList();
        Set<Long> teacherIds = new LinkedHashSet<>();
        for (CmAssignment a : list) {
            if (a.getTeacherId() != null) teacherIds.add(a.getTeacherId());
        }

        Map<Long, CommunityVOs.UserBriefVO> teachers = userHelper.loadUserBriefs(teacherIds);
        Map<Long, Integer> subCounts = new HashMap<>();
        List<CmAssignmentSubmissionMapper.AssignmentCountRow> cRows = submissionMapper.countByAssignmentIds(ids);
        if (cRows != null) {
            for (CmAssignmentSubmissionMapper.AssignmentCountRow r : cRows) {
                subCounts.put(r.assignmentId(), r.cnt());
            }
        }

        Map<Long, CmAssignmentSubmission> mySubs = new HashMap<>();
        List<CmAssignmentSubmission> mine = submissionMapper.selectByUserAndAssignments(userId, ids);
        if (mine != null) {
            for (CmAssignmentSubmission s : mine) {
                mySubs.put(s.getAssignmentId(), s);
            }
        }

        List<CommunityVOs.AssignmentSummaryVO> out = new ArrayList<>(list.size());
        for (CmAssignment a : list) {
            CommunityVOs.UserBriefVO t = teachers.getOrDefault(
                    a.getTeacherId(), CommunityUserHelper.fallbackBrief(a.getTeacherId()));
            CmAssignmentSubmission my = mySubs.get(a.getId());
            out.add(new CommunityVOs.AssignmentSummaryVO(
                    a.getId(),
                    a.getClassId(),
                    a.getTitle(),
                    a.getDescription(),
                    a.getSubjectId(),
                    a.getSubjectName(),
                    t.displayName(),
                    a.getStatus() == null ? "PUBLISHED" : a.getStatus(),
                    a.getQuestionCount() == null ? 0 : a.getQuestionCount(),
                    subCounts.getOrDefault(a.getId(), 0),
                    memberCount,
                    CommunityUserHelper.toMillis(a.getDeadlineAt()),
                    CommunityUserHelper.toMillis(a.getCreatedAt()),
                    my != null,
                    my == null ? null : my.getCorrectCount(),
                    my == null ? null : my.getEarnedScore(),
                    my == null ? null : my.getMaxScore(),
                    my == null ? null : my.getDurationSeconds()
            ));
        }
        return out;
    }
}
