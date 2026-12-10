package org.leon.practicemodule.community;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.mapper.CmPostCommentMapper;
import org.leon.practicemodule.community.mapper.CmPostLikeMapper;
import org.leon.practicemodule.community.mapper.CmPostMapper;
import org.leon.practicemodule.community.mapper.CommunityUserReadMapper;
import org.leon.practicemodule.community.pojo.CmPost;
import org.leon.practicemodule.community.pojo.CmPostComment;
import org.leon.practicemodule.community.pojo.CmPostLike;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.service.CommunityMomentService;
import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommunityMomentServiceTest {

    private CmPostMapper postMapper;
    private CmPostLikeMapper likeMapper;
    private CmPostCommentMapper commentMapper;
    private CmClassMemberMapper memberMapper;
    private CmClassroomMapper classroomMapper;
    private CommunityUserReadMapper userReadMapper;
    private CommunityMomentService service;

    @BeforeEach
    void setUp() {
        postMapper = mock(CmPostMapper.class);
        likeMapper = mock(CmPostLikeMapper.class);
        commentMapper = mock(CmPostCommentMapper.class);
        memberMapper = mock(CmClassMemberMapper.class);
        classroomMapper = mock(CmClassroomMapper.class);
        userReadMapper = mock(CommunityUserReadMapper.class);

        CommunityUserHelper userHelper = new CommunityUserHelper(userReadMapper, classroomMapper, memberMapper);
        service = new CommunityMomentService(
                postMapper, likeMapper, commentMapper, memberMapper, classroomMapper, userHelper);
    }

    @Test
    @DisplayName("发布空白动态被拒绝，正常公开动态带配图和标签成功发布")
    void createPost_validatesAndPersists() {
        PracticeException emptyEx = assertThrows(PracticeException.class,
                () -> service.createPost(10L, new CommunityRequests.CreatePostReq("   ", null, "PUBLIC", List.of(), List.of())));
        assertEquals(PracticeErrorCode.BAD_REQUEST, emptyEx.errorCode());

        doAnswer(inv -> {
            CmPost p = inv.getArgument(0);
            p.setId(77L);
            return 1;
        }).when(postMapper).insert(any(CmPost.class));
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(10L, "leo", "USER", "利奥", "/user/avatar/10.png")
        ));

        CommunityVOs.PostVO post = service.createPost(10L, new CommunityRequests.CreatePostReq(
                "今天刷完动态规划专题！", null, "PUBLIC",
                List.of("/practice/community/media/10_abcdef1234567890.png"),
                List.of("刷题打卡", "动态规划")
        ));

        assertEquals(77L, post.id());
        assertEquals("PUBLIC", post.visibility());
        assertEquals(1, post.images().size());
        assertEquals(2, post.tags().size());
        assertTrue(post.canDelete());
    }

    @Test
    @DisplayName("点赞切换与评论回复正确解析被回复用户")
    void toggleLike_andReplyComment() {
        CmPost post = new CmPost();
        post.setId(88L);
        post.setAuthorId(10L);
        post.setVisibility("PUBLIC");
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setCreatedAt(new Date());
        when(postMapper.selectById(88L)).thenReturn(post);

        // 首次点赞
        when(likeMapper.selectOne(88L, 20L)).thenReturn(null);
        CmPostLike newLike = new CmPostLike();
        newLike.setPostId(88L);
        newLike.setUserId(20L);
        when(likeMapper.selectByPostId(88L)).thenReturn(List.of(newLike));
        when(userReadMapper.selectBriefByIds(any())).thenReturn(List.of(
                new CommunityUserReadMapper.UserBriefRow(20L, "mika", "USER", "米卡", null),
                new CommunityUserReadMapper.UserBriefRow(10L, "leo", "USER", "利奥", null)
        ));

        CommunityVOs.LikeToggleVO liked = service.toggleLike(20L, 88L);
        assertTrue(liked.liked());
        assertEquals(1, liked.likeCount());
        assertEquals("米卡", liked.likers().get(0).displayName());

        // 发表回复评论
        CmPostComment parent = new CmPostComment();
        parent.setId(301L);
        parent.setPostId(88L);
        parent.setAuthorId(10L);
        when(commentMapper.selectById(301L)).thenReturn(parent);
        doAnswer(inv -> {
            CmPostComment c = inv.getArgument(0);
            c.setId(302L);
            return 1;
        }).when(commentMapper).insert(any(CmPostComment.class));

        CommunityVOs.PostCommentVO reply = service.addComment(20L, 88L,
                new CommunityRequests.CreateCommentReq("太强了求笔记！", 301L));
        assertEquals(302L, reply.id());
        assertEquals(301L, reply.replyToCommentId());
        assertEquals(10L, reply.replyToUserId());
        assertEquals("利奥", reply.replyToUserName());
    }

    @Test
    @DisplayName("非作者且非管理员不可删除他人公开动态")
    void deletePost_forbidsStranger() {
        CmPost post = new CmPost();
        post.setId(99L);
        post.setAuthorId(10L);
        post.setVisibility("PUBLIC");
        when(postMapper.selectById(99L)).thenReturn(post);
        when(userReadMapper.selectBriefById(20L)).thenReturn(
                new CommunityUserReadMapper.UserBriefRow(20L, "stranger", "USER", "路人", null)
        );

        PracticeException ex = assertThrows(PracticeException.class, () -> service.deletePost(20L, 99L));
        assertEquals(PracticeErrorCode.FORBIDDEN, ex.errorCode());
    }
}
