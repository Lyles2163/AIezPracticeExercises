package org.leon.practicemodule.graph.service;

import com.fasterxml.jackson.core.type.TypeReference;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.graph.mapper.KgChapterMapper;
import org.leon.practicemodule.graph.mapper.KgCourseMapper;
import org.leon.practicemodule.graph.mapper.KgEdgeMapper;
import org.leon.practicemodule.graph.mapper.KgNodeMapper;
import org.leon.practicemodule.graph.mapper.KgUserNodeProgressMapper;
import org.leon.practicemodule.graph.pojo.GraphRequests;
import org.leon.practicemodule.graph.pojo.KgChapter;
import org.leon.practicemodule.graph.pojo.KgCourse;
import org.leon.practicemodule.graph.pojo.KgEdge;
import org.leon.practicemodule.graph.pojo.KgNode;
import org.leon.practicemodule.graph.pojo.KgUserNodeProgress;
import org.leon.practicemodule.graph.pojo.vo.GraphVOs;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 知识图谱核心服务：
 * - 多课程多章节图谱查询（支持单章 1..N 或 0=全课程全景）
 * - 5 状态动态推导：LOCKED（未解锁）/ AVAILABLE（可学习）/ LEARNING（学习中）/ QUIZ_PENDING（待测验）/ MASTERED（已掌握）
 * - 通关小测验自动判分、自动晋级 MASTERED 并计算新解锁的后继知识点
 * - 个人学习笔记持久化与自定义知识点/前置关系扩展
 */
@Service
public class KnowledgeGraphService {

    public static final String STATUS_LOCKED = "LOCKED";
    public static final String STATUS_AVAILABLE = "AVAILABLE";
    public static final String STATUS_LEARNING = "LEARNING";
    public static final String STATUS_QUIZ_PENDING = "QUIZ_PENDING";
    public static final String STATUS_MASTERED = "MASTERED";
    public static final String REL_PREREQUISITE = "PREREQUISITE";
    public static final String REL_RELATED = "RELATED";
    public static final int QUIZ_PASS_SCORE = 60;

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<KnowledgeGraphSeedData.QuizSeed>> QUIZ_LIST_TYPE = new TypeReference<>() {};
    private static final Set<String> ALLOWED_IMPORTANCE = Set.of("CORE", "IMPORTANT", "NORMAL");

    private final KgCourseMapper courseMapper;
    private final KgChapterMapper chapterMapper;
    private final KgNodeMapper nodeMapper;
    private final KgEdgeMapper edgeMapper;
    private final KgUserNodeProgressMapper progressMapper;

    public KnowledgeGraphService(KgCourseMapper courseMapper,
                                 KgChapterMapper chapterMapper,
                                 KgNodeMapper nodeMapper,
                                 KgEdgeMapper edgeMapper,
                                 KgUserNodeProgressMapper progressMapper) {
        this.courseMapper = courseMapper;
        this.chapterMapper = chapterMapper;
        this.nodeMapper = nodeMapper;
        this.edgeMapper = edgeMapper;
        this.progressMapper = progressMapper;
    }

    public void seedDefaultCoursesIfEmpty() {
        KnowledgeGraphSeedData.seedAll(courseMapper, chapterMapper, nodeMapper, edgeMapper);
    }

    public List<GraphVOs.CourseSummaryVO> listCourses(Long userId) {
        List<KgCourse> courses = courseMapper.selectAllOrdered();
        if (courses == null || courses.isEmpty()) {
            return List.of();
        }
        List<KgChapter> chapters = chapterMapper.selectAll();
        List<KgNode> nodes = nodeMapper.selectAllVisible(userId);
        List<KgUserNodeProgress> progresses = progressMapper.selectByUser(userId);

        Map<Long, Integer> chapCountByCourse = new HashMap<>();
        if (chapters != null) {
            for (KgChapter c : chapters) {
                chapCountByCourse.merge(c.getCourseId(), 1, Integer::sum);
            }
        }
        Map<Long, Integer> nodeCountByCourse = new HashMap<>();
        if (nodes != null) {
            for (KgNode n : nodes) {
                nodeCountByCourse.merge(n.getCourseId(), 1, Integer::sum);
            }
        }
        Map<Long, Integer> masteredByCourse = new HashMap<>();
        if (progresses != null) {
            for (KgUserNodeProgress p : progresses) {
                if (STATUS_MASTERED.equalsIgnoreCase(p.getStatus())) {
                    masteredByCourse.merge(p.getCourseId(), 1, Integer::sum);
                }
            }
        }

        List<GraphVOs.CourseSummaryVO> out = new ArrayList<>(courses.size());
        for (KgCourse c : courses) {
            out.add(new GraphVOs.CourseSummaryVO(
                    c.getId(),
                    c.getCourseKey(),
                    c.getTitle(),
                    c.getSubtitle(),
                    c.getAccentColor(),
                    c.getSubjectHint(),
                    chapCountByCourse.getOrDefault(c.getId(), 0),
                    nodeCountByCourse.getOrDefault(c.getId(), 0),
                    masteredByCourse.getOrDefault(c.getId(), 0)
            ));
        }
        return out;
    }

    /**
     * 获取指定课程的章节图谱（chapterNo = 0 返回全课程全景，1..N 返回对应章节图谱）。
     */
    public GraphVOs.CourseGraphVO getCourseGraph(Long userId, String courseKey, Integer rawChapterNo) {
        KgCourse course = resolveCourse(courseKey);
        List<KgChapter> chapters = chapterMapper.selectByCourse(course.getId());
        if (chapters == null) chapters = List.of();

        List<KgNode> allNodes = nodeMapper.selectVisibleByCourse(course.getId(), userId);
        if (allNodes == null) allNodes = List.of();

        List<KgEdge> allEdges = edgeMapper.selectByCourse(course.getId());
        if (allEdges == null) allEdges = List.of();

        List<KgUserNodeProgress> progresses = progressMapper.selectByUserAndCourse(userId, course.getId());
        Map<Long, KgUserNodeProgress> progressMap = new HashMap<>();
        if (progresses != null) {
            for (KgUserNodeProgress p : progresses) {
                progressMap.put(p.getNodeId(), p);
            }
        }

        Map<Long, KgNode> nodeById = new LinkedHashMap<>();
        for (KgNode n : allNodes) {
            nodeById.put(n.getId(), n);
        }

        // 计算每章节节点数、边数、掌握数
        Map<Integer, Integer> chapNodeCnt = new HashMap<>();
        Map<Integer, Integer> chapMasteredCnt = new HashMap<>();
        int totalMastered = 0;
        for (KgNode n : allNodes) {
            chapNodeCnt.merge(n.getChapterNo(), 1, Integer::sum);
            KgUserNodeProgress p = progressMap.get(n.getId());
            if (p != null && STATUS_MASTERED.equalsIgnoreCase(p.getStatus())) {
                chapMasteredCnt.merge(n.getChapterNo(), 1, Integer::sum);
                totalMastered++;
            }
        }
        Map<Integer, Integer> chapEdgeCnt = new HashMap<>();
        for (KgEdge e : allEdges) {
            KgNode from = nodeById.get(e.getFromNodeId());
            KgNode to = nodeById.get(e.getToNodeId());
            if (from != null && to != null && from.getChapterNo().equals(to.getChapterNo())) {
                chapEdgeCnt.merge(from.getChapterNo(), 1, Integer::sum);
            }
        }

        List<GraphVOs.ChapterSummaryVO> chapterVOs = new ArrayList<>(chapters.size());
        for (KgChapter ch : chapters) {
            chapterVOs.add(new GraphVOs.ChapterSummaryVO(
                    ch.getChapterNo(),
                    ch.getTitle(),
                    ch.getDescription(),
                    chapNodeCnt.getOrDefault(ch.getChapterNo(), 0),
                    chapEdgeCnt.getOrDefault(ch.getChapterNo(), 0),
                    chapMasteredCnt.getOrDefault(ch.getChapterNo(), 0)
            ));
        }

        int activeChapterNo = rawChapterNo == null
                ? (chapters.isEmpty() ? 0 : chapters.get(0).getChapterNo())
                : Math.max(0, rawChapterNo);

        String activeChapterTitle = "全课程知识全景";
        if (activeChapterNo > 0) {
            for (KgChapter ch : chapters) {
                if (ch.getChapterNo() == activeChapterNo) {
                    activeChapterTitle = ch.getTitle();
                    break;
                }
            }
        }

        // 计算整个课程每个节点的同章前置关系（保证切入任意章节都有天然起点，不至于整章锁死）
        Map<Long, List<Long>> sameChapPrereqs = new HashMap<>();
        Map<Long, List<Long>> allNextMap = new HashMap<>();
        Map<Long, List<Long>> allPrereqMap = new HashMap<>();
        for (KgEdge e : allEdges) {
            KgNode from = nodeById.get(e.getFromNodeId());
            KgNode to = nodeById.get(e.getToNodeId());
            if (from == null || to == null) continue;
            if (REL_PREREQUISITE.equalsIgnoreCase(e.getRelationType())) {
                allPrereqMap.computeIfAbsent(to.getId(), k -> new ArrayList<>()).add(from.getId());
                allNextMap.computeIfAbsent(from.getId(), k -> new ArrayList<>()).add(to.getId());
                if (from.getChapterNo().equals(to.getChapterNo())) {
                    sameChapPrereqs.computeIfAbsent(to.getId(), k -> new ArrayList<>()).add(from.getId());
                }
            }
        }

        Map<Long, String> statusMap = computeEffectiveStatuses(allNodes, sameChapPrereqs, progressMap);

        // 筛选当前视图要展示的节点和边
        Set<Long> viewNodeIds = new LinkedHashSet<>();
        List<KgNode> viewNodes = new ArrayList<>();
        for (KgNode n : allNodes) {
            if (activeChapterNo == 0 || n.getChapterNo() == activeChapterNo) {
                viewNodes.add(n);
                viewNodeIds.add(n.getId());
            }
        }

        List<GraphVOs.GraphEdgeVO> viewEdges = new ArrayList<>();
        for (KgEdge e : allEdges) {
            if (viewNodeIds.contains(e.getFromNodeId()) && viewNodeIds.contains(e.getToNodeId())) {
                viewEdges.add(new GraphVOs.GraphEdgeVO(
                        e.getId(),
                        e.getFromNodeId(),
                        e.getToNodeId(),
                        e.getRelationType(),
                        e.getLabel()
                ));
            }
        }

        int locked = 0, available = 0, learning = 0, quizPending = 0, mastered = 0;
        List<Long> starterIds = new ArrayList<>();
        List<GraphVOs.GraphNodeVO> nodeVOs = new ArrayList<>(viewNodes.size());

        for (KgNode n : viewNodes) {
            String st = statusMap.getOrDefault(n.getId(), STATUS_AVAILABLE);
            switch (st) {
                case STATUS_LOCKED -> locked++;
                case STATUS_AVAILABLE -> available++;
                case STATUS_LEARNING -> learning++;
                case STATUS_QUIZ_PENDING -> quizPending++;
                case STATUS_MASTERED -> mastered++;
                default -> available++;
            }

            List<Long> chapPrereqs = sameChapPrereqs.getOrDefault(n.getId(), List.of());
            boolean isStarter = chapPrereqs.isEmpty();
            if (isStarter && starterIds.size() < 8) {
                starterIds.add(n.getId());
            }

            KgUserNodeProgress prog = progressMap.get(n.getId());
            List<String> formulas = CommunityUserHelper.fromJson(n.getFormulasJson(), STRING_LIST_TYPE, List.of());
            List<String> pitfalls = CommunityUserHelper.fromJson(n.getPitfallsJson(), STRING_LIST_TYPE, List.of());
            List<KnowledgeGraphSeedData.QuizSeed> rawQuizzes = CommunityUserHelper.fromJson(
                    n.getQuizJson(), QUIZ_LIST_TYPE, List.of());

            List<GraphVOs.QuizQuestionVO> safeQuizzes = new ArrayList<>(rawQuizzes.size());
            for (int i = 0; i < rawQuizzes.size(); i++) {
                KnowledgeGraphSeedData.QuizSeed qs = rawQuizzes.get(i);
                safeQuizzes.add(new GraphVOs.QuizQuestionVO(
                        i, qs.stem(), qs.options() == null ? List.of() : qs.options(), null, null));
            }

            List<Long> scopedPrereqs = activeChapterNo == 0
                    ? allPrereqMap.getOrDefault(n.getId(), List.of())
                    : chapPrereqs;
            List<Long> scopedNexts = allNextMap.getOrDefault(n.getId(), List.of())
                    .stream()
                    .filter(viewNodeIds::contains)
                    .toList();

            nodeVOs.add(new GraphVOs.GraphNodeVO(
                    n.getId(),
                    n.getChapterNo(),
                    n.getNodeKey(),
                    n.getTitle(),
                    n.getSummary(),
                    n.getNodeType() == null ? "概念" : n.getNodeType(),
                    n.getImportance() == null ? "IMPORTANT" : n.getImportance(),
                    n.getDifficulty() == null ? 2 : n.getDifficulty(),
                    st,
                    formulas,
                    pitfalls,
                    safeQuizzes,
                    prog == null || prog.getQuizBestScore() == null ? 0 : prog.getQuizBestScore(),
                    prog == null || prog.getQuizAttempts() == null ? 0 : prog.getQuizAttempts(),
                    prog == null ? "" : (prog.getPersonalNote() == null ? "" : prog.getPersonalNote()),
                    scopedPrereqs,
                    scopedNexts,
                    isStarter,
                    n.getCreatorId() != null && n.getCreatorId() > 0,
                    prog == null ? null : CommunityUserHelper.toMillis(prog.getMasteredAt())
            ));
        }

        GraphVOs.CourseSummaryVO courseSummary = new GraphVOs.CourseSummaryVO(
                course.getId(),
                course.getCourseKey(),
                course.getTitle(),
                course.getSubtitle(),
                course.getAccentColor(),
                course.getSubjectHint(),
                chapters.size(),
                allNodes.size(),
                totalMastered
        );

        return new GraphVOs.CourseGraphVO(
                courseSummary,
                chapterVOs,
                activeChapterNo,
                activeChapterTitle,
                nodeVOs.size(),
                viewEdges.size(),
                new GraphVOs.StatusCountsVO(locked, available, learning, quizPending, mastered),
                starterIds,
                nodeVOs,
                viewEdges
        );
    }

    @Transactional
    public GraphVOs.StatusUpdateVO updateNodeStatus(Long userId, Long nodeId, GraphRequests.UpdateStatusReq req) {
        KgNode node = requireVisibleNode(userId, nodeId);
        String target = req == null || req.status() == null ? "" : req.status().trim().toUpperCase(Locale.ROOT);

        Set<Long> beforeUnlocked = snapshotUnlockedNodeIds(userId, node.getCourseId());

        if ("RESET".equals(target) || STATUS_AVAILABLE.equals(target)) {
            progressMapper.deleteOne(userId, nodeId);
            return new GraphVOs.StatusUpdateVO(nodeId, STATUS_AVAILABLE, List.of());
        }

        if (!STATUS_LEARNING.equals(target) && !STATUS_QUIZ_PENDING.equals(target) && !STATUS_MASTERED.equals(target)) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "状态必须是 LEARNING / QUIZ_PENDING / MASTERED / RESET");
        }

        upsertProgress(userId, node, target, null, null, null);

        List<Long> newlyUnlocked = List.of();
        if (STATUS_MASTERED.equals(target)) {
            newlyUnlocked = diffNewlyUnlocked(userId, node.getCourseId(), beforeUnlocked, nodeId);
        }
        return new GraphVOs.StatusUpdateVO(nodeId, target, newlyUnlocked);
    }

    @Transactional
    public String saveNodeNote(Long userId, Long nodeId, GraphRequests.SaveNoteReq req) {
        KgNode node = requireVisibleNode(userId, nodeId);
        String noteText = req == null || req.personalNote() == null ? "" : req.personalNote().trim();
        if (noteText.length() > 3000) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "个人学习笔记不能超过 3000 字");
        }
        upsertProgress(userId, node, null, null, null, noteText);
        return noteText;
    }

    @Transactional
    public GraphVOs.QuizSubmitVO submitNodeQuiz(Long userId, Long nodeId, GraphRequests.SubmitQuizReq req) {
        KgNode node = requireVisibleNode(userId, nodeId);
        List<KnowledgeGraphSeedData.QuizSeed> quizzes = CommunityUserHelper.fromJson(
                node.getQuizJson(), QUIZ_LIST_TYPE, List.of());
        if (quizzes.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "该知识点暂未配置通关测验题，可直接标记掌握");
        }

        Map<Integer, String> userAnsMap = new HashMap<>();
        if (req != null && req.answers() != null) {
            for (GraphRequests.QuizAnswerItem item : req.answers()) {
                if (item != null) {
                    userAnsMap.put(item.index(), item.answer() == null ? "" : item.answer().trim().toUpperCase(Locale.ROOT));
                }
            }
        }

        Set<Long> beforeUnlocked = snapshotUnlockedNodeIds(userId, node.getCourseId());

        int correctCount = 0;
        List<GraphVOs.QuizResultItemVO> items = new ArrayList<>(quizzes.size());
        for (int i = 0; i < quizzes.size(); i++) {
            KnowledgeGraphSeedData.QuizSeed q = quizzes.get(i);
            String expected = q.answer() == null ? "" : q.answer().trim().toUpperCase(Locale.ROOT);
            String given = userAnsMap.getOrDefault(i, "");
            boolean ok = !expected.isEmpty() && expected.equals(given);
            if (ok) correctCount++;
            items.add(new GraphVOs.QuizResultItemVO(i, given, expected, ok, q.explanation()));
        }

        int score = (int) Math.round(correctCount * 100.0 / quizzes.size());
        boolean passed = score >= QUIZ_PASS_SCORE;
        String nextStatus = passed ? STATUS_MASTERED : STATUS_QUIZ_PENDING;

        upsertProgress(userId, node, nextStatus, score, true, null);

        List<Long> newlyUnlocked = passed
                ? diffNewlyUnlocked(userId, node.getCourseId(), beforeUnlocked, nodeId)
                : List.of();

        return new GraphVOs.QuizSubmitVO(
                nodeId,
                quizzes.size(),
                correctCount,
                score,
                passed,
                nextStatus,
                newlyUnlocked,
                items
        );
    }

    @Transactional
    public GraphVOs.GraphNodeVO createCustomNode(Long userId, String courseKey, GraphRequests.CreateNodeReq req) {
        KgCourse course = resolveCourse(courseKey);
        if (req == null || req.title() == null || req.title().trim().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请填写知识点名称");
        }
        String title = req.title().trim();
        if (title.length() > 80) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "知识点名称不能超过 80 字");
        }
        String summary = req.summary() == null || req.summary().trim().isEmpty()
                ? "自定义扩展知识点"
                : req.summary().trim();
        if (summary.length() > 480) {
            summary = summary.substring(0, 480);
        }

        int chapterNo = req.chapterNo() == null || req.chapterNo() <= 0 ? 1 : req.chapterNo();
        String importance = req.importance() == null ? "IMPORTANT" : req.importance().trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_IMPORTANCE.contains(importance)) {
            importance = "IMPORTANT";
        }
        String nodeType = req.nodeType() == null || req.nodeType().trim().isEmpty() ? "概念" : req.nodeType().trim();
        int difficulty = req.difficulty() == null ? 2 : Math.max(1, Math.min(3, req.difficulty()));

        KgNode node = new KgNode();
        node.setCourseId(course.getId());
        node.setChapterNo(chapterNo);
        node.setNodeKey("u_" + userId + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        node.setTitle(title);
        node.setSummary(summary);
        node.setFormulasJson(CommunityUserHelper.toJson(req.formulas() == null ? List.of() : req.formulas()));
        node.setPitfallsJson(CommunityUserHelper.toJson(req.pitfalls() == null ? List.of() : req.pitfalls()));
        node.setQuizJson("[]");
        node.setDifficulty(difficulty);
        node.setImportance(importance);
        node.setNodeType(nodeType);
        node.setSortOrder(999);
        node.setCreatorId(userId);
        node.setCreatedAt(new Date());
        nodeMapper.insert(node);

        List<Long> validPrereqs = new ArrayList<>();
        if (req.prereqNodeIds() != null) {
            for (Long pid : req.prereqNodeIds()) {
                if (pid == null || pid.equals(node.getId())) continue;
                KgNode pre = nodeMapper.selectById(pid);
                if (pre != null && course.getId().equals(pre.getCourseId())) {
                    KgEdge edge = new KgEdge();
                    edge.setCourseId(course.getId());
                    edge.setFromNodeId(pid);
                    edge.setToNodeId(node.getId());
                    edge.setRelationType(REL_PREREQUISITE);
                    edge.setLabel("前置知识");
                    edgeMapper.insert(edge);
                    validPrereqs.add(pid);
                }
            }
        }

        String status = validPrereqs.isEmpty() ? STATUS_AVAILABLE : STATUS_LOCKED;
        return new GraphVOs.GraphNodeVO(
                node.getId(),
                chapterNo,
                node.getNodeKey(),
                title,
                summary,
                nodeType,
                importance,
                difficulty,
                status,
                req.formulas() == null ? List.of() : req.formulas(),
                req.pitfalls() == null ? List.of() : req.pitfalls(),
                List.of(),
                0,
                0,
                "",
                validPrereqs,
                List.of(),
                validPrereqs.isEmpty(),
                true,
                null
        );
    }

    // ==================== 内部辅助 ====================

    private KgCourse resolveCourse(String courseKey) {
        if (courseKey != null && !courseKey.isBlank()) {
            KgCourse byKey = courseMapper.selectByKey(courseKey.trim());
            if (byKey != null) return byKey;
        }
        List<KgCourse> all = courseMapper.selectAllOrdered();
        if (all != null && !all.isEmpty()) {
            return all.get(0);
        }
        throw new PracticeException(PracticeErrorCode.NOT_FOUND, "知识图谱课程尚未初始化");
    }

    private KgNode requireVisibleNode(Long userId, Long nodeId) {
        if (nodeId == null || nodeId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "知识点 ID 无效");
        }
        KgNode node = nodeMapper.selectById(nodeId);
        if (node == null || (node.getCreatorId() != null && node.getCreatorId() > 0 && !userId.equals(node.getCreatorId()))) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "知识点不存在或无权限访问");
        }
        return node;
    }

    private void upsertProgress(Long userId,
                                KgNode node,
                                String nextStatus,
                                Integer quizScore,
                                Boolean incrementAttempt,
                                String personalNote) {
        KgUserNodeProgress existing = progressMapper.selectOne(userId, node.getId());
        Date now = new Date();
        if (existing == null) {
            KgUserNodeProgress p = new KgUserNodeProgress();
            p.setUserId(userId);
            p.setCourseId(node.getCourseId());
            p.setNodeId(node.getId());
            p.setStatus(nextStatus != null ? nextStatus : STATUS_LEARNING);
            p.setQuizBestScore(quizScore == null ? 0 : quizScore);
            p.setQuizAttempts(Boolean.TRUE.equals(incrementAttempt) ? 1 : 0);
            p.setPersonalNote(personalNote);
            if (STATUS_MASTERED.equals(p.getStatus())) {
                p.setMasteredAt(now);
            }
            p.setUpdatedAt(now);
            progressMapper.insert(p);
        } else {
            if (nextStatus != null) {
                // 已掌握的节点再次做测验若未及格，保留已掌握状态以免退化
                if (!STATUS_MASTERED.equalsIgnoreCase(existing.getStatus()) || STATUS_MASTERED.equals(nextStatus)) {
                    existing.setStatus(nextStatus);
                }
                if (STATUS_MASTERED.equals(nextStatus) && existing.getMasteredAt() == null) {
                    existing.setMasteredAt(now);
                }
            }
            if (quizScore != null) {
                int prev = existing.getQuizBestScore() == null ? 0 : existing.getQuizBestScore();
                existing.setQuizBestScore(Math.max(prev, quizScore));
            }
            if (Boolean.TRUE.equals(incrementAttempt)) {
                int prev = existing.getQuizAttempts() == null ? 0 : existing.getQuizAttempts();
                existing.setQuizAttempts(prev + 1);
            }
            if (personalNote != null) {
                existing.setPersonalNote(personalNote);
            }
            existing.setUpdatedAt(now);
            progressMapper.updateById(existing);
        }
    }

    private Set<Long> snapshotUnlockedNodeIds(Long userId, Long courseId) {
        List<KgNode> nodes = nodeMapper.selectVisibleByCourse(courseId, userId);
        List<KgEdge> edges = edgeMapper.selectByCourse(courseId);
        List<KgUserNodeProgress> progresses = progressMapper.selectByUserAndCourse(userId, courseId);

        Map<Long, KgNode> nodeById = new HashMap<>();
        if (nodes != null) for (KgNode n : nodes) nodeById.put(n.getId(), n);

        Map<Long, List<Long>> sameChapPrereqs = new HashMap<>();
        if (edges != null) {
            for (KgEdge e : edges) {
                if (!REL_PREREQUISITE.equalsIgnoreCase(e.getRelationType())) continue;
                KgNode f = nodeById.get(e.getFromNodeId());
                KgNode t = nodeById.get(e.getToNodeId());
                if (f != null && t != null && f.getChapterNo().equals(t.getChapterNo())) {
                    sameChapPrereqs.computeIfAbsent(t.getId(), k -> new ArrayList<>()).add(f.getId());
                }
            }
        }
        Map<Long, KgUserNodeProgress> progMap = new HashMap<>();
        if (progresses != null) for (KgUserNodeProgress p : progresses) progMap.put(p.getNodeId(), p);

        Map<Long, String> statuses = computeEffectiveStatuses(nodes == null ? List.of() : nodes, sameChapPrereqs, progMap);
        Set<Long> unlocked = new HashSet<>();
        for (Map.Entry<Long, String> entry : statuses.entrySet()) {
            if (!STATUS_LOCKED.equals(entry.getValue())) {
                unlocked.add(entry.getKey());
            }
        }
        return unlocked;
    }

    private List<Long> diffNewlyUnlocked(Long userId, Long courseId, Set<Long> beforeUnlocked, Long selfId) {
        Set<Long> after = snapshotUnlockedNodeIds(userId, courseId);
        List<Long> newly = new ArrayList<>();
        for (Long id : after) {
            if (!id.equals(selfId) && !beforeUnlocked.contains(id)) {
                newly.add(id);
            }
        }
        return newly;
    }

    /** 根据同章前置依赖和用户已有进度，精确推导出 5 种学习状态。 */
    public static Map<Long, String> computeEffectiveStatuses(List<KgNode> nodes,
                                                             Map<Long, List<Long>> prereqMap,
                                                             Map<Long, KgUserNodeProgress> progressMap) {
        Set<Long> masteredIds = new HashSet<>();
        for (Map.Entry<Long, KgUserNodeProgress> e : progressMap.entrySet()) {
            if (e.getValue() != null && STATUS_MASTERED.equalsIgnoreCase(e.getValue().getStatus())) {
                masteredIds.add(e.getKey());
            }
        }

        Map<Long, String> result = new HashMap<>();
        for (KgNode n : nodes) {
            KgUserNodeProgress prog = progressMap.get(n.getId());
            if (prog != null && prog.getStatus() != null && !prog.getStatus().isBlank()) {
                result.put(n.getId(), prog.getStatus().toUpperCase(Locale.ROOT));
                continue;
            }
            List<Long> prereqs = prereqMap.getOrDefault(n.getId(), Collections.emptyList());
            boolean allDone = true;
            for (Long pid : prereqs) {
                if (!masteredIds.contains(pid)) {
                    allDone = false;
                    break;
                }
            }
            result.put(n.getId(), allDone ? STATUS_AVAILABLE : STATUS_LOCKED);
        }
        return result;
    }
}
