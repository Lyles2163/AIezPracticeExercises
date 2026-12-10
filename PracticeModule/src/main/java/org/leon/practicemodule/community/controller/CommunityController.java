package org.leon.practicemodule.community.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityAssignmentService;
import org.leon.practicemodule.community.service.CommunityClassService;
import org.leon.practicemodule.community.service.CommunityLeaderboardService;
import org.leon.practicemodule.community.service.CommunityMediaStorage;
import org.leon.practicemodule.community.service.CommunityMomentService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 圈子与班级协作模块接口（复走 /practice/** 网关 JWT 链路与 X-User-Name 身份解析）：
 * - 班级管理与成员角色
 * - 老师发布班级练习 / 学生作答自动判分 / 题库检索
 * - 班级刷题时长 & 学习时长双榜 + 专注学习打卡
 * - 学友朋友圈动态 / 图片上传 / 点赞 / 评论回复
 */
@RestController
@RequestMapping("/practice/community")
public class CommunityController {

    private final UserIdentityService userIdentityService;
    private final CommunityClassService classService;
    private final CommunityAssignmentService assignmentService;
    private final CommunityLeaderboardService leaderboardService;
    private final CommunityMomentService momentService;
    private final CommunityMediaStorage mediaStorage;

    public CommunityController(UserIdentityService userIdentityService,
                               CommunityClassService classService,
                               CommunityAssignmentService assignmentService,
                               CommunityLeaderboardService leaderboardService,
                               CommunityMomentService momentService,
                               CommunityMediaStorage mediaStorage) {
        this.userIdentityService = userIdentityService;
        this.classService = classService;
        this.assignmentService = assignmentService;
        this.leaderboardService = leaderboardService;
        this.momentService = momentService;
        this.mediaStorage = mediaStorage;
    }

    // ==================== 班级管理 ====================

    @GetMapping("/classes")
    public Result<CommunityVOs.ClassesOverviewVO> listClasses(@RequestHeader("X-User-Name") String userName) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(classService.listOverview(userId));
    }

    @LogBiz(value = "创建班级", type = "COMMUNITY_CLASS_CREATE")
    @PostMapping("/classes")
    public Result<CommunityVOs.ClassCardVO> createClass(@RequestHeader("X-User-Name") String userName,
                                                        @RequestBody CommunityRequests.CreateClassReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(classService.createClass(userId, req));
    }

    @LogBiz(value = "加入班级", type = "COMMUNITY_CLASS_JOIN")
    @PostMapping("/classes/join")
    public Result<CommunityVOs.ClassCardVO> joinClass(@RequestHeader("X-User-Name") String userName,
                                                      @RequestBody CommunityRequests.JoinClassReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(classService.joinClass(userId, req));
    }

    @GetMapping("/classes/{classId}")
    public Result<CommunityVOs.ClassDetailVO> getClassDetail(@RequestHeader("X-User-Name") String userName,
                                                             @PathVariable Long classId) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(classService.getClassDetail(userId, classId));
    }

    @LogBiz(value = "退出班级", type = "COMMUNITY_CLASS_LEAVE")
    @PostMapping("/classes/{classId}/leave")
    public Result<Void> leaveClass(@RequestHeader("X-User-Name") String userName,
                                   @PathVariable Long classId) {
        Long userId = userIdentityService.resolveUserId(userName);
        classService.leaveClass(userId, classId);
        return Result.success(null);
    }

    @LogBiz(value = "调整班级成员角色", type = "COMMUNITY_MEMBER_ROLE")
    @PutMapping("/classes/{classId}/members/{targetUserId}/role")
    public Result<Void> updateMemberRole(@RequestHeader("X-User-Name") String userName,
                                         @PathVariable Long classId,
                                         @PathVariable Long targetUserId,
                                         @RequestBody CommunityRequests.UpdateMemberRoleReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        classService.updateMemberRole(userId, classId, targetUserId, req);
        return Result.success(null);
    }

    @LogBiz(value = "移出班级成员", type = "COMMUNITY_MEMBER_REMOVE")
    @DeleteMapping("/classes/{classId}/members/{targetUserId}")
    public Result<Void> removeMember(@RequestHeader("X-User-Name") String userName,
                                     @PathVariable Long classId,
                                     @PathVariable Long targetUserId) {
        Long userId = userIdentityService.resolveUserId(userName);
        classService.removeMember(userId, classId, targetUserId);
        return Result.success(null);
    }

    // ==================== 班级习题与题库选题 ====================

    @GetMapping("/question-bank/search")
    public Result<List<CommunityVOs.QuestionBankPickVO>> searchQuestionBank(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer limit) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(assignmentService.searchQuestionBank(userId, subjectId, keyword, limit));
    }

    @GetMapping("/classes/{classId}/assignments")
    public Result<List<CommunityVOs.AssignmentSummaryVO>> listAssignments(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long classId) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(assignmentService.listClassAssignments(userId, classId));
    }

    @LogBiz(value = "发布班级练习", type = "COMMUNITY_ASSIGNMENT_PUBLISH")
    @PostMapping("/classes/{classId}/assignments")
    public Result<CommunityVOs.AssignmentSummaryVO> publishAssignment(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long classId,
            @RequestBody CommunityRequests.CreateAssignmentReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(assignmentService.publishAssignment(userId, classId, req));
    }

    @GetMapping("/assignments/{assignmentId}")
    public Result<CommunityVOs.AssignmentDetailVO> getAssignmentDetail(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long assignmentId) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(assignmentService.getAssignmentDetail(userId, assignmentId));
    }

    @LogBiz(value = "提交班级练习", type = "COMMUNITY_ASSIGNMENT_SUBMIT")
    @PostMapping("/assignments/{assignmentId}/submit")
    public Result<CommunityVOs.SubmitAssignmentVO> submitAssignment(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long assignmentId,
            @RequestBody CommunityRequests.SubmitAssignmentReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(assignmentService.submitAssignment(userId, assignmentId, req));
    }

    @LogBiz(value = "修改班级练习状态", type = "COMMUNITY_ASSIGNMENT_STATUS")
    @PutMapping("/assignments/{assignmentId}/status")
    public Result<Void> updateAssignmentStatus(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long assignmentId,
            @RequestBody CommunityRequests.UpdateAssignmentStatusReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        assignmentService.updateAssignmentStatus(userId, assignmentId, req);
        return Result.success(null);
    }

    @LogBiz(value = "删除班级练习", type = "COMMUNITY_ASSIGNMENT_DELETE")
    @DeleteMapping("/assignments/{assignmentId}")
    public Result<Void> deleteAssignment(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long assignmentId) {
        Long userId = userIdentityService.resolveUserId(userName);
        assignmentService.deleteAssignment(userId, assignmentId);
        return Result.success(null);
    }

    // ==================== 排行榜与学习打卡 ====================

    @GetMapping("/classes/{classId}/leaderboard")
    public Result<CommunityVOs.LeaderboardVO> getClassLeaderboard(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long classId,
            @RequestParam(defaultValue = "drill") String metric,
            @RequestParam(defaultValue = "week") String period) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(leaderboardService.getClassLeaderboard(userId, classId, metric, period));
    }

    @LogBiz(value = "专注学习打卡", type = "COMMUNITY_STUDY_CHECKIN")
    @PostMapping("/study/checkin")
    public Result<CommunityVOs.StudyCheckinVO> checkinStudy(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody CommunityRequests.StudyCheckinReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(leaderboardService.checkinStudy(userId, req));
    }

    // ==================== 朋友圈动态与媒体 ====================

    @GetMapping("/posts")
    public Result<CommunityVOs.PostFeedVO> listPosts(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam(defaultValue = "all") String scope,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) Long cursor,
            @RequestParam(required = false) Integer limit) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(momentService.listFeed(userId, scope, classId, cursor, limit));
    }

    @LogBiz(value = "发布圈子动态", type = "COMMUNITY_POST_CREATE")
    @PostMapping("/posts")
    public Result<CommunityVOs.PostVO> createPost(
            @RequestHeader("X-User-Name") String userName,
            @RequestBody CommunityRequests.CreatePostReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(momentService.createPost(userId, req));
    }

    @LogBiz(value = "删除圈子动态", type = "COMMUNITY_POST_DELETE")
    @DeleteMapping("/posts/{postId}")
    public Result<Void> deletePost(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long postId) {
        Long userId = userIdentityService.resolveUserId(userName);
        momentService.deletePost(userId, postId);
        return Result.success(null);
    }

    @PostMapping("/posts/{postId}/like")
    public Result<CommunityVOs.LikeToggleVO> toggleLike(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long postId) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(momentService.toggleLike(userId, postId));
    }

    @LogBiz(value = "发表动态评论", type = "COMMUNITY_COMMENT_CREATE")
    @PostMapping("/posts/{postId}/comments")
    public Result<CommunityVOs.PostCommentVO> addComment(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long postId,
            @RequestBody CommunityRequests.CreateCommentReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(momentService.addComment(userId, postId, req));
    }

    @LogBiz(value = "删除动态评论", type = "COMMUNITY_COMMENT_DELETE")
    @DeleteMapping("/comments/{commentId}")
    public Result<Void> deleteComment(
            @RequestHeader("X-User-Name") String userName,
            @PathVariable Long commentId) {
        Long userId = userIdentityService.resolveUserId(userName);
        momentService.deleteComment(userId, commentId);
        return Result.success(null);
    }

    @PostMapping("/media/upload")
    public Result<CommunityVOs.MediaUploadVO> uploadMedia(
            @RequestHeader("X-User-Name") String userName,
            @RequestParam("file") MultipartFile file) {
        Long userId = userIdentityService.resolveUserId(userName);
        String filename = mediaStorage.save(userId, file);
        return Result.success(new CommunityVOs.MediaUploadVO("/practice/community/media/" + filename));
    }

    @GetMapping("/media/{filename}")
    public ResponseEntity<byte[]> getMedia(@PathVariable String filename) {
        CommunityMediaStorage.MediaResource res = mediaStorage.load(filename);
        if (res == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(res.contentType()))
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate())
                .body(res.bytes());
    }
}
