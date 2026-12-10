package org.leon.practicemodule.community;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.mapper.CmWallNoteLikeMapper;
import org.leon.practicemodule.community.mapper.CmWallNoteMapper;
import org.leon.practicemodule.community.mapper.CmWallNoteReplyMapper;
import org.leon.practicemodule.community.mapper.CmWallNoteReportMapper;
import org.leon.practicemodule.community.mapper.CommunityUserReadMapper;
import org.leon.practicemodule.community.pojo.CmWallNote;
import org.leon.practicemodule.community.pojo.CmWallNoteReply;
import org.leon.practicemodule.community.pojo.WallRequests;
import org.leon.practicemodule.community.pojo.vo.WallVOs;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.community.service.MessageWallService;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MessageWallServiceTest {

    private CmWallNoteMapper noteMapper;
    private CmWallNoteLikeMapper likeMapper;
    private CmWallNoteReplyMapper replyMapper;
    private CmWallNoteReportMapper reportMapper;
    private CommunityUserReadMapper userReadMapper;
    private MessageWallService service;

    @BeforeEach
    void setUp() {
        noteMapper = mock(CmWallNoteMapper.class);
        likeMapper = mock(CmWallNoteLikeMapper.class);
        replyMapper = mock(CmWallNoteReplyMapper.class);
        reportMapper = mock(CmWallNoteReportMapper.class);
        userReadMapper = mock(CommunityUserReadMapper.class);

        CommunityUserHelper userHelper = new CommunityUserHelper(
                userReadMapper, mock(CmClassroomMapper.class), mock(CmClassMemberMapper.class));
        service = new MessageWallService(noteMapper, likeMapper, replyMapper, reportMapper, userHelper);
    }

    @Test
    @DisplayName("发布匿名便签遮蔽真实身份但保留本人拖动和删除权限，且自动螺旋避让已有卡片")
    void createAnonymousNote_masksIdentity_andAvoidsCollision() {
        when(userReadMapper.selectBriefById(10L)).thenReturn(
                new CommunityUserReadMapper.UserBriefRow(10L, "alice", "USER", "爱丽丝", "/user/avatar/10.png")
        );
        CmWallNote center = new CmWallNote();
        center.setId(1L);
        center.setPosX(0);
        center.setPosY(0);
        when(noteMapper.selectActiveNotes(200)).thenReturn(List.of(center));
        doAnswer(inv -> {
            CmWallNote n = inv.getArgument(0);
            n.setId(101L);
            return 1;
        }).when(noteMapper).insert(any(CmWallNote.class));

        WallVOs.WallNoteVO vo = service.createNote(10L, new WallRequests.CreateNoteReq(
                "愿所有努力都有回响！", "green", null, null, true, "夜航船", null));

        assertEquals(101L, vo.id());
        assertEquals("夜航船", vo.authorName());
        assertNull(vo.authorAvatarUrl());
        assertEquals(0L, vo.authorId());
        assertTrue(vo.anonymous());
        assertTrue(vo.canMove());
        assertTrue(vo.canDelete());
        assertEquals("green", vo.color());
        // 避开了 (0, 0)
        assertTrue(Math.abs(vo.posX()) >= 235 || Math.abs(vo.posY()) >= 205);
    }

    @Test
    @DisplayName("拖动便签位置校验权限（非本人非管理员拒绝）并限制画布坐标边界")
    void moveNote_checksPermissionAndClampsBounds() {
        CmWallNote note = new CmWallNote();
        note.setId(20L);
        note.setAuthorId(10L);
        note.setContent("测试便签");
        note.setColor("yellow");
        note.setPosX(100);
        note.setPosY(100);
        note.setRotation(BigDecimal.ZERO);
        note.setStatus(1);
        when(noteMapper.selectById(20L)).thenReturn(note);

        when(userReadMapper.selectBriefById(99L)).thenReturn(
                new CommunityUserReadMapper.UserBriefRow(99L, "bob", "USER", "路人", null)
        );
        PracticeException forbidden = assertThrows(PracticeException.class,
                () -> service.moveNote(99L, 20L, new WallRequests.MoveNoteReq(200, 300)));
        assertEquals(PracticeErrorCode.FORBIDDEN, forbidden.errorCode());

        when(userReadMapper.selectBriefById(10L)).thenReturn(
                new CommunityUserReadMapper.UserBriefRow(10L, "alice", "USER", "爱丽丝", null)
        );
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(10L, "alice", "USER", "爱丽丝", null)
        ));

        WallVOs.WallNoteVO moved = service.moveNote(10L, 20L, new WallRequests.MoveNoteReq(99999, -99999));
        assertEquals(MessageWallService.WORLD_BOUND, moved.posX());
        assertEquals(-MessageWallService.WORLD_BOUND, moved.posY());
        verify(noteMapper).updatePosition(20L, MessageWallService.WORLD_BOUND, -MessageWallService.WORLD_BOUND);
    }

    @Test
    @DisplayName("点赞、楼中楼回复、幂等举报与管理员精选切换正常工作")
    void likeReplyReportAndFeatured_workAsExpected() {
        CmWallNote note = new CmWallNote();
        note.setId(30L);
        note.setAuthorId(10L);
        note.setContent("四六级稳过！");
        note.setColor("pink");
        note.setLikeCount(5);
        note.setReplyCount(0);
        note.setReportCount(0);
        note.setFeatured(0);
        note.setStatus(1);
        note.setCreatedAt(new Date());
        when(noteMapper.selectById(30L)).thenReturn(note);

        // 点赞
        when(likeMapper.selectOne(30L, 20L)).thenReturn(null);
        WallVOs.WallLikeVO liked = service.toggleLike(20L, 30L);
        assertTrue(liked.liked());
        assertEquals(6, liked.likeCount());

        // 楼中楼回复
        CmWallNoteReply parent = new CmWallNoteReply();
        parent.setId(500L);
        parent.setNoteId(30L);
        parent.setAuthorId(10L);
        when(replyMapper.selectById(500L)).thenReturn(parent);
        doAnswer(inv -> {
            CmWallNoteReply r = inv.getArgument(0);
            r.setId(501L);
            return 1;
        }).when(replyMapper).insert(any(CmWallNoteReply.class));
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(20L, "mika", "USER", "米卡", null),
                new CommunityUserReadMapper.UserBriefRow(10L, "alice", "USER", "爱丽丝", null)
        ));

        WallVOs.WallReplyVO reply = service.addReply(20L, 30L, new WallRequests.CreateReplyReq("沾沾喜气！", 500L));
        assertEquals(501L, reply.id());
        assertEquals("爱丽丝", reply.replyToUserName());
        verify(noteMapper).adjustReplyCount(30L, 1);

        // 举报
        when(reportMapper.selectOne(30L, 20L)).thenReturn(null);
        WallVOs.WallReportVO rep = service.reportNote(20L, 30L, new WallRequests.ReportNoteReq("测试举报"));
        assertTrue(rep.reported());
        assertEquals(1, rep.reportCount());

        // 普通用户不能设精选，管理员可以
        when(userReadMapper.selectBriefById(20L)).thenReturn(
                new CommunityUserReadMapper.UserBriefRow(20L, "mika", "USER", "米卡", null));
        PracticeException nonAdmin = assertThrows(PracticeException.class,
                () -> service.toggleFeatured(20L, 30L, new WallRequests.ToggleFeaturedReq(true, "FEATURED")));
        assertEquals(PracticeErrorCode.FORBIDDEN, nonAdmin.errorCode());

        when(userReadMapper.selectBriefById(1L)).thenReturn(
                new CommunityUserReadMapper.UserBriefRow(1L, "admin", "ADMIN", "管理员", null));
        WallVOs.WallNoteVO featured = service.toggleFeatured(1L, 30L, new WallRequests.ToggleFeaturedReq(true, "FEATURED"));
        assertTrue(featured.featured());
        assertEquals("FEATURED", featured.cardStyle());
    }
}
