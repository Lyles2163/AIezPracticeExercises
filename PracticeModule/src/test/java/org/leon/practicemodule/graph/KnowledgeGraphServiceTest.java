package org.leon.practicemodule.graph;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.service.CommunityUserHelper;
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
import org.leon.practicemodule.graph.service.KnowledgeGraphSeedData;
import org.leon.practicemodule.graph.service.KnowledgeGraphService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KnowledgeGraphServiceTest {

    private KgCourseMapper courseMapper;
    private KgChapterMapper chapterMapper;
    private KgNodeMapper nodeMapper;
    private KgEdgeMapper edgeMapper;
    private KgUserNodeProgressMapper progressMapper;
    private KnowledgeGraphService service;

    @BeforeEach
    void setUp() {
        courseMapper = mock(KgCourseMapper.class);
        chapterMapper = mock(KgChapterMapper.class);
        nodeMapper = mock(KgNodeMapper.class);
        edgeMapper = mock(KgEdgeMapper.class);
        progressMapper = mock(KgUserNodeProgressMapper.class);
        service = new KnowledgeGraphService(courseMapper, chapterMapper, nodeMapper, edgeMapper, progressMapper);
    }

    @Test
    @DisplayName("5状态动态推导：无前置起点可学习，有未掌握前置锁定，前置全部掌握后自动解锁")
    void computeEffectiveStatuses_unlocksDownstreamWhenPrereqsMastered() {
        KgNode n1 = node(1L, 1, "映射");
        KgNode n2 = node(2L, 1, "复合函数");
        KgNode n3 = node(3L, 1, "函数极限");

        Map<Long, List<Long>> prereqs = Map.of(
                2L, List.of(1L),
                3L, List.of(2L)
        );

        // 初始：n1 可学习，n2/n3 未解锁
        Map<Long, String> initial = KnowledgeGraphService.computeEffectiveStatuses(
                List.of(n1, n2, n3), prereqs, Map.of());
        assertEquals("AVAILABLE", initial.get(1L));
        assertEquals("LOCKED", initial.get(2L));
        assertEquals("LOCKED", initial.get(3L));

        // n1 掌握后：n2 解锁为 AVAILABLE，n3 仍 LOCKED
        KgUserNodeProgress p1 = new KgUserNodeProgress();
        p1.setNodeId(1L);
        p1.setStatus("MASTERED");
        Map<Long, String> afterMaster1 = KnowledgeGraphService.computeEffectiveStatuses(
                List.of(n1, n2, n3), prereqs, Map.of(1L, p1));
        assertEquals("MASTERED", afterMaster1.get(1L));
        assertEquals("AVAILABLE", afterMaster1.get(2L));
        assertEquals("LOCKED", afterMaster1.get(3L));
    }

    @Test
    @DisplayName("通关小测验达标自动晋级 MASTERED 并返回新解锁后继节点，且列表接口不泄题答案")
    void submitNodeQuiz_passesAndUnlocksDownstream() {
        KgCourse c = new KgCourse();
        c.setId(1L);
        c.setCourseKey("gaoshu");
        c.setTitle("高等数学");
        when(courseMapper.selectByKey("gaoshu")).thenReturn(c);

        KgChapter ch = new KgChapter();
        ch.setCourseId(1L);
        ch.setChapterNo(1);
        ch.setTitle("函数与极限");
        when(chapterMapper.selectByCourse(1L)).thenReturn(List.of(ch));

        KgNode n1 = node(10L, 1, "无穷小");
        n1.setQuizJson(CommunityUserHelper.toJson(List.of(
                new KnowledgeGraphSeedData.QuizSeed("1+1=?", List.of("A. 1", "B. 2"), "B", "等于2"),
                new KnowledgeGraphSeedData.QuizSeed("2+2=?", List.of("A. 4", "B. 5"), "A", "等于4")
        )));
        KgNode n2 = node(20L, 1, "等价无穷小");

        KgEdge edge = new KgEdge();
        edge.setId(100L);
        edge.setCourseId(1L);
        edge.setFromNodeId(10L);
        edge.setToNodeId(20L);
        edge.setRelationType("PREREQUISITE");

        when(nodeMapper.selectVisibleByCourse(1L, 7L)).thenReturn(List.of(n1, n2));
        when(nodeMapper.selectById(10L)).thenReturn(n1);
        when(edgeMapper.selectByCourse(1L)).thenReturn(List.of(edge));

        // 列表查询不暴露测验答案
        when(progressMapper.selectByUserAndCourse(7L, 1L)).thenReturn(List.of());
        GraphVOs.CourseGraphVO before = service.getCourseGraph(7L, "gaoshu", 1);
        assertEquals(1, before.statusCounts().available());
        assertEquals(1, before.statusCounts().locked());
        assertNull(before.nodes().get(0).quizQuestions().get(0).answer());

        // 模拟提交测验：第 1 次查进度返回空，insert 后第 2 次查进度返回已掌握 n1
        KgUserNodeProgress mastered10 = new KgUserNodeProgress();
        mastered10.setNodeId(10L);
        mastered10.setCourseId(1L);
        mastered10.setUserId(7L);
        mastered10.setStatus("MASTERED");
        when(progressMapper.selectByUserAndCourse(7L, 1L))
                .thenReturn(List.of())
                .thenReturn(List.of(mastered10));

        GraphVOs.QuizSubmitVO res = service.submitNodeQuiz(7L, 10L, new GraphRequests.SubmitQuizReq(List.of(
                new GraphRequests.QuizAnswerItem(0, "B"),
                new GraphRequests.QuizAnswerItem(1, "A")
        )));

        assertTrue(res.passed());
        assertEquals(100, res.score());
        assertEquals("MASTERED", res.newStatus());
        assertEquals(List.of(20L), res.newlyUnlockedNodeIds());
        verify(progressMapper).insert(any(KgUserNodeProgress.class));
    }

    private static KgNode node(Long id, int ch, String title) {
        KgNode n = new KgNode();
        n.setId(id);
        n.setCourseId(1L);
        n.setChapterNo(ch);
        n.setNodeKey("k_" + id);
        n.setTitle(title);
        n.setSummary("summary");
        n.setNodeType("概念");
        n.setImportance("CORE");
        n.setDifficulty(2);
        n.setCreatorId(0L);
        return n;
    }
}
