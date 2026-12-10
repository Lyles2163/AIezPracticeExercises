package org.leon.practicemodule.graph.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.graph.pojo.GraphRequests;
import org.leon.practicemodule.graph.pojo.vo.GraphVOs;
import org.leon.practicemodule.graph.service.KnowledgeGraphService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识图谱接口（复走 /practice/** 网关 JWT 链路与 X-User-Name 身份解析）：
 * - 课程目录、章节图谱（含 5 状态计算与推荐起点）
 * - 状态流转、个人笔记、通关小测验自动解锁后继节点、自定义新增知识点
 */
@RestController
@RequestMapping("/practice/graph")
public class KnowledgeGraphController {

    private final UserIdentityService userIdentityService;
    private final KnowledgeGraphService graphService;

    public KnowledgeGraphController(UserIdentityService userIdentityService,
                                    KnowledgeGraphService graphService) {
        this.userIdentityService = userIdentityService;
        this.graphService = graphService;
    }

    @GetMapping("/courses")
    public Result<List<GraphVOs.CourseSummaryVO>> listCourses(@RequestHeader("X-User-Name") String userName) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(graphService.listCourses(userId));
    }

    @GetMapping("/courses/{courseKey}")
    public Result<GraphVOs.CourseGraphVO> getCourseGraph(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable String courseKey,
            @RequestParam(required = false) Integer chapterNo) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(graphService.getCourseGraph(userId, courseKey, chapterNo));
    }

    @LogBiz(value = "更新知识点学习状态", type = "GRAPH_NODE_STATUS")
    @PutMapping("/nodes/{nodeId}/status")
    public Result<GraphVOs.StatusUpdateVO> updateNodeStatus(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long nodeId,
            @RequestBody GraphRequests.UpdateStatusReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(graphService.updateNodeStatus(userId, nodeId, req));
    }

    @PutMapping("/nodes/{nodeId}/note")
    public Result<String> saveNodeNote(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long nodeId,
            @RequestBody GraphRequests.SaveNoteReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(graphService.saveNodeNote(userId, nodeId, req));
    }

    @LogBiz(value = "提交知识点通关测验", type = "GRAPH_NODE_QUIZ")
    @PostMapping("/nodes/{nodeId}/quiz")
    public Result<GraphVOs.QuizSubmitVO> submitNodeQuiz(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long nodeId,
            @RequestBody GraphRequests.SubmitQuizReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(graphService.submitNodeQuiz(userId, nodeId, req));
    }

    @LogBiz(value = "自定义添加知识点", type = "GRAPH_NODE_CREATE")
    @PostMapping("/courses/{courseKey}/nodes")
    public Result<GraphVOs.GraphNodeVO> createCustomNode(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable String courseKey,
            @RequestBody GraphRequests.CreateNodeReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(graphService.createCustomNode(userId, courseKey, req));
    }
}
