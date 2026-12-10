package org.leon.practicemodule.community.controller;

import org.leon.commonjwt.pojo.Result;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.practicemodule.community.pojo.WallRequests;
import org.leon.practicemodule.community.pojo.vo.WallVOs;
import org.leon.practicemodule.community.service.MessageWallService;
import org.leon.practicemodule.service.UserIdentityService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 无限画布留言墙接口（复走 /practice/** 网关 JWT 链路与 X-User-Name 身份解析）：
 * - 便签列表、自由坐标贴签、拖拽调位置、删除
 * - 点赞切换、楼中楼回复列表/发表/删除、精选切换、幂等举报
 */
@RestController
@RequestMapping("/practice/wall")
public class MessageWallController {

    private final UserIdentityService userIdentityService;
    private final MessageWallService wallService;

    public MessageWallController(UserIdentityService userIdentityService,
                                 MessageWallService wallService) {
        this.userIdentityService = userIdentityService;
        this.wallService = wallService;
    }

    @GetMapping("/notes")
    public Result<WallVOs.WallOverviewVO> listNotes(@RequestHeader("X-User-Name") String userName) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.listNotes(userId));
    }

    @LogBiz(value = "发布留言墙便签", type = "WALL_NOTE_CREATE")
    @PostMapping("/notes")
    public Result<WallVOs.WallNoteVO> createNote(@RequestHeader("X-User-Name") String userName,
                                                 @RequestBody WallRequests.CreateNoteReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.createNote(userId, req));
    }

    @PutMapping("/notes/{noteId}/position")
    public Result<WallVOs.WallNoteVO> moveNote(@RequestHeader("X-User-Name") String userName,
                                               @PathVariable Long noteId,
                                               @RequestBody WallRequests.MoveNoteReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.moveNote(userId, noteId, req));
    }

    @LogBiz(value = "删除留言墙便签", type = "WALL_NOTE_DELETE")
    @DeleteMapping("/notes/{noteId}")
    public Result<Void> deleteNote(@RequestHeader("X-User-Name") String userName,
                                   @PathVariable Long noteId) {
        Long userId = userIdentityService.resolveUserId(userName);
        wallService.deleteNote(userId, noteId);
        return Result.success(null);
    }

    @PostMapping("/notes/{noteId}/like")
    public Result<WallVOs.WallLikeVO> toggleLike(@RequestHeader("X-User-Name") String userName,
                                                 @PathVariable Long noteId) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.toggleLike(userId, noteId));
    }

    @LogBiz(value = "切换留言墙精选", type = "WALL_NOTE_FEATURE")
    @PutMapping("/notes/{noteId}/featured")
    public Result<WallVOs.WallNoteVO> toggleFeatured(@RequestHeader("X-User-Name") String userName,
                                                     @PathVariable Long noteId,
                                                     @RequestBody(required = false) WallRequests.ToggleFeaturedReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.toggleFeatured(userId, noteId, req));
    }

    @LogBiz(value = "举报留言墙便签", type = "WALL_NOTE_REPORT")
    @PostMapping("/notes/{noteId}/report")
    public Result<WallVOs.WallReportVO> reportNote(@RequestHeader("X-User-Name") String userName,
                                                   @PathVariable Long noteId,
                                                   @RequestBody(required = false) WallRequests.ReportNoteReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.reportNote(userId, noteId, req));
    }

    @GetMapping("/notes/{noteId}/replies")
    public Result<List<WallVOs.WallReplyVO>> listReplies(@RequestHeader("X-User-Name") String userName,
                                                         @PathVariable Long noteId) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.listReplies(userId, noteId));
    }

    @LogBiz(value = "回复留言墙便签", type = "WALL_REPLY_CREATE")
    @PostMapping("/notes/{noteId}/replies")
    public Result<WallVOs.WallReplyVO> addReply(@RequestHeader("X-User-Name") String userName,
                                                @PathVariable Long noteId,
                                                @RequestBody WallRequests.CreateReplyReq req) {
        Long userId = userIdentityService.resolveUserId(userName);
        return Result.success(wallService.addReply(userId, noteId, req));
    }

    @LogBiz(value = "删除留言墙回复", type = "WALL_REPLY_DELETE")
    @DeleteMapping("/replies/{replyId}")
    public Result<Void> deleteReply(@RequestHeader("X-User-Name") String userName,
                                    @PathVariable Long replyId) {
        Long userId = userIdentityService.resolveUserId(userName);
        wallService.deleteReply(userId, replyId);
        return Result.success(null);
    }
}
