package org.leon.practicemodule.community.service;

import com.fasterxml.jackson.core.type.TypeReference;
import org.leon.practicemodule.cache.CacheInvalidator;
import org.leon.practicemodule.cache.CacheKeys;
import org.leon.practicemodule.cache.PracticeCache;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.mapper.CmPostCommentMapper;
import org.leon.practicemodule.community.mapper.CmPostLikeMapper;
import org.leon.practicemodule.community.mapper.CmPostMapper;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CmClassroom;
import org.leon.practicemodule.community.pojo.CmPost;
import org.leon.practicemodule.community.pojo.CmPostComment;
import org.leon.practicemodule.community.pojo.CmPostLike;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 圈子朋友圈动态服务：发布图文动态、按全部/班级流式分页、点赞切换、评论与回复。 */
@Service
public class CommunityMomentService {

    private static final int MAX_CONTENT_CHARS = 2000;
    private static final int MAX_COMMENT_CHARS = 600;
    private static final int MAX_IMAGES = 9;
    private static final int MAX_TAGS = 6;
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final CmPostMapper postMapper;
    private final CmPostLikeMapper likeMapper;
    private final CmPostCommentMapper commentMapper;
    private final CmClassMemberMapper memberMapper;
    private final CmClassroomMapper classroomMapper;
    private final CommunityUserHelper userHelper;

    @Autowired(required = false)
    private PracticeCache cache;

    @Autowired(required = false)
    private CacheInvalidator invalidator;

    private void onPostChanged() {
        if (invalidator != null) {
            invalidator.onPostChanged();
        }
    }

    public CommunityMomentService(CmPostMapper postMapper,
                                  CmPostLikeMapper likeMapper,
                                  CmPostCommentMapper commentMapper,
                                  CmClassMemberMapper memberMapper,
                                  CmClassroomMapper classroomMapper,
                                  CommunityUserHelper userHelper) {
        this.postMapper = postMapper;
        this.likeMapper = likeMapper;
        this.commentMapper = commentMapper;
        this.memberMapper = memberMapper;
        this.classroomMapper = classroomMapper;
        this.userHelper = userHelper;
    }

    public CommunityVOs.PostFeedVO listFeed(Long userId,
                                            String rawScope,
                                            Long classId,
                                            Long cursorId,
                                            Integer rawLimit) {
        int limit = rawLimit == null ? 15 : Math.max(1, Math.min(rawLimit, 40));
        String scopeNorm = rawScope == null ? "all" : rawScope.trim().toLowerCase(Locale.ROOT);
        // likedByMe / canDelete 是用户维度，key 必须带 userId 与全部筛选参数
        String key = CacheKeys.postFeed(userId + ":" + scopeNorm + ":"
                + (classId == null ? "-" : classId) + ":"
                + (cursorId == null ? "-" : cursorId) + ":" + limit);
        if (cache != null) {
            CommunityVOs.PostFeedVO cached = cache.get(key, CommunityVOs.PostFeedVO.class);
            if (cached != null) {
                return cached;
            }
        }
        CommunityVOs.PostFeedVO result = loadFeed(userId, scopeNorm, classId, cursorId, limit);
        if (cache != null) {
            cache.set(key, result, CacheKeys.DYNAMIC_TTL);
        }
        return result;
    }

    private CommunityVOs.PostFeedVO loadFeed(Long userId,
                                             String scope,
                                             Long classId,
                                             Long cursorId,
                                             int limit) {
        List<CmClassMember> myMemberships = memberMapper.selectByUser(userId);
        Map<Long, String> myRoleByClass = new HashMap<>();
        List<Long> myClassIds = new ArrayList<>();
        if (myMemberships != null) {
            for (CmClassMember m : myMemberships) {
                myRoleByClass.put(m.getClassId(), m.getRole());
                myClassIds.add(m.getClassId());
            }
        }

        List<CmPost> fetched;
        if ("class".equals(scope) && classId != null) {
            userHelper.requireMember(classId, userId);
            fetched = postMapper.selectClassFeed(classId, cursorId, limit + 1);
        } else {
            fetched = postMapper.selectVisibleFeed(myClassIds, cursorId, limit + 1);
        }
        if (fetched == null || fetched.isEmpty()) {
            return new CommunityVOs.PostFeedVO(List.of(), null, false);
        }

        boolean hasMore = fetched.size() > limit;
        List<CmPost> page = hasMore ? fetched.subList(0, limit) : fetched;
        Long nextCursor = hasMore ? page.get(page.size() - 1).getId() : null;

        List<CommunityVOs.PostVO> items = hydratePosts(page, userId, myRoleByClass);
        return new CommunityVOs.PostFeedVO(items, nextCursor, hasMore);
    }

    @Transactional
    public CommunityVOs.PostVO createPost(Long userId, CommunityRequests.CreatePostReq req) {
        if (req == null) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        String content = req.content() == null ? "" : req.content().trim();
        List<String> images = sanitizeImages(req.images());
        if (content.isEmpty() && images.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请填写动态内容或上传图片");
        }
        if (content.length() > MAX_CONTENT_CHARS) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "动态内容最多 " + MAX_CONTENT_CHARS + " 字");
        }
        List<String> tags = sanitizeTags(req.tags());

        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility().trim().toUpperCase(Locale.ROOT);
        if (!"PUBLIC".equals(visibility) && !"CLASS".equals(visibility)) {
            visibility = "PUBLIC";
        }
        Long classId = req.classId();
        if ("CLASS".equals(visibility)) {
            if (classId == null) {
                throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "仅本班可见的动态必须指定班级");
            }
            userHelper.requireMember(classId, userId);
        } else if (classId != null) {
            userHelper.requireMember(classId, userId);
        }

        CmPost post = new CmPost();
        post.setAuthorId(userId);
        post.setClassId(classId);
        post.setVisibility(visibility);
        post.setContent(content);
        post.setImagesJson(images.isEmpty() ? null : CommunityUserHelper.toJson(images));
        post.setTagsJson(tags.isEmpty() ? null : CommunityUserHelper.toJson(tags));
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setCreatedAt(new Date());
        post.setUpdatedAt(new Date());
        postMapper.insert(post);

        Map<Long, String> myRoles = new HashMap<>();
        if (classId != null) {
            CmClassMember m = memberMapper.selectOne(classId, userId);
            if (m != null) myRoles.put(classId, m.getRole());
        }
        CommunityVOs.PostVO vo = hydratePosts(List.of(post), userId, myRoles).get(0);
        onPostChanged();
        return vo;
    }

    @Transactional
    public void deletePost(Long userId, Long postId) {
        CmPost post = requireVisiblePost(userId, postId);
        boolean canDelete = userId.equals(post.getAuthorId())
                || (post.getClassId() != null && userHelper.canManageClass(post.getClassId(), userId))
                || userHelper.isSystemAdmin(userId);
        if (!canDelete) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "无权删除该动态");
        }
        likeMapper.deleteByPostId(postId);
        commentMapper.deleteByPostId(postId);
        postMapper.deleteById(postId);
        onPostChanged();
    }

    @Transactional
    public CommunityVOs.LikeToggleVO toggleLike(Long userId, Long postId) {
        CmPost post = requireVisiblePost(userId, postId);
        CmPostLike existing = likeMapper.selectOne(postId, userId);
        boolean liked;
        if (existing != null) {
            int deleted = likeMapper.deleteOne(postId, userId);
            if (deleted > 0) {
                postMapper.adjustLikeCount(postId, -1);
            }
            liked = false;
        } else {
            CmPostLike like = new CmPostLike();
            like.setPostId(postId);
            like.setUserId(userId);
            like.setCreatedAt(new Date());
            try {
                likeMapper.insert(like);
                postMapper.adjustLikeCount(postId, 1);
            } catch (DuplicateKeyException ignored) {
                // 并发重复点击幂等视为已点赞
            }
            liked = true;
        }

        List<CmPostLike> likes = likeMapper.selectByPostId(postId);
        if (likes == null) likes = List.of();
        List<Long> likerIds = likes.stream().map(CmPostLike::getUserId).distinct().toList();
        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(likerIds);
        List<CommunityVOs.PostLikerVO> likerVOs = new ArrayList<>(likes.size());
        for (CmPostLike l : likes) {
            CommunityVOs.UserBriefVO b = briefs.getOrDefault(l.getUserId(), CommunityUserHelper.fallbackBrief(l.getUserId()));
            likerVOs.add(new CommunityVOs.PostLikerVO(l.getUserId(), b.displayName()));
        }
        int count = likes.size();
        // 以明细行数为准返回最新数量，避免极端并发漂移
        if (post.getLikeCount() == null || post.getLikeCount() != count) {
            post.setLikeCount(count);
        }
        onPostChanged();
        return new CommunityVOs.LikeToggleVO(postId, liked, count, likerVOs);
    }

    @Transactional
    public CommunityVOs.PostCommentVO addComment(Long userId, Long postId, CommunityRequests.CreateCommentReq req) {
        CmPost post = requireVisiblePost(userId, postId);
        if (req == null || req.content() == null || req.content().trim().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "评论内容不能为空");
        }
        String text = req.content().trim();
        if (text.length() > MAX_COMMENT_CHARS) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "评论内容最多 " + MAX_COMMENT_CHARS + " 字");
        }

        Long replyToCommentId = req.replyToCommentId();
        Long replyToUserId = null;
        if (replyToCommentId != null) {
            CmPostComment parent = commentMapper.selectById(replyToCommentId);
            if (parent == null || !postId.equals(parent.getPostId())) {
                throw new PracticeException(PracticeErrorCode.NOT_FOUND, "被回复的评论不存在");
            }
            replyToUserId = parent.getAuthorId();
        }

        CmPostComment comment = new CmPostComment();
        comment.setPostId(postId);
        comment.setAuthorId(userId);
        comment.setReplyToCommentId(replyToCommentId);
        comment.setReplyToUserId(replyToUserId);
        comment.setContent(text);
        comment.setCreatedAt(new Date());
        commentMapper.insert(comment);
        postMapper.adjustCommentCount(postId, 1);

        Set<Long> uids = new LinkedHashSet<>();
        uids.add(userId);
        if (replyToUserId != null) uids.add(replyToUserId);
        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(uids);
        CommunityVOs.UserBriefVO author = briefs.getOrDefault(userId, CommunityUserHelper.fallbackBrief(userId));
        String replyToName = replyToUserId == null
                ? null
                : briefs.getOrDefault(replyToUserId, CommunityUserHelper.fallbackBrief(replyToUserId)).displayName();

        onPostChanged();
        return new CommunityVOs.PostCommentVO(
                comment.getId(),
                postId,
                userId,
                author.displayName(),
                author.avatarUrl(),
                replyToCommentId,
                replyToUserId,
                replyToName,
                comment.getContent(),
                true,
                CommunityUserHelper.toMillis(comment.getCreatedAt())
        );
    }

    @Transactional
    public void deleteComment(Long userId, Long commentId) {
        if (commentId == null || commentId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "评论ID不合法");
        }
        CmPostComment comment = commentMapper.selectById(commentId);
        if (comment == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "评论不存在");
        }
        CmPost post = postMapper.selectById(comment.getPostId());
        boolean canDelete = userId.equals(comment.getAuthorId())
                || (post != null && userId.equals(post.getAuthorId()))
                || (post != null && post.getClassId() != null && userHelper.canManageClass(post.getClassId(), userId))
                || userHelper.isSystemAdmin(userId);
        if (!canDelete) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "无权删除该评论");
        }
        int deleted = commentMapper.deleteById(commentId);
        if (deleted > 0 && post != null) {
            postMapper.adjustCommentCount(post.getId(), -1);
        }
        onPostChanged();
    }

    private CmPost requireVisiblePost(Long userId, Long postId) {
        if (postId == null || postId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "动态ID不合法");
        }
        CmPost post = postMapper.selectById(postId);
        if (post == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "动态不存在或已被删除");
        }
        if ("CLASS".equalsIgnoreCase(post.getVisibility()) && post.getClassId() != null) {
            userHelper.requireMember(post.getClassId(), userId);
        }
        return post;
    }

    private List<CommunityVOs.PostVO> hydratePosts(List<CmPost> posts,
                                                   Long currentUserId,
                                                   Map<Long, String> myRoleByClass) {
        if (posts == null || posts.isEmpty()) return List.of();
        boolean isAdmin = userHelper.isSystemAdmin(currentUserId);

        List<Long> postIds = posts.stream().map(CmPost::getId).toList();
        List<CmPostLike> allLikes = likeMapper.selectByPostIds(postIds);
        List<CmPostComment> allComments = commentMapper.selectByPostIds(postIds);
        if (allLikes == null) allLikes = List.of();
        if (allComments == null) allComments = List.of();

        Set<Long> userIds = new LinkedHashSet<>();
        Set<Long> classIds = new LinkedHashSet<>();
        for (CmPost p : posts) {
            userIds.add(p.getAuthorId());
            if (p.getClassId() != null) classIds.add(p.getClassId());
        }
        for (CmPostLike l : allLikes) userIds.add(l.getUserId());
        for (CmPostComment c : allComments) {
            userIds.add(c.getAuthorId());
            if (c.getReplyToUserId() != null) userIds.add(c.getReplyToUserId());
        }

        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(userIds);
        Map<Long, String> classNames = new HashMap<>();
        if (!classIds.isEmpty()) {
            List<CmClassroom> classes = classroomMapper.selectActiveByIds(classIds);
            if (classes != null) {
                for (CmClassroom c : classes) classNames.put(c.getId(), c.getName());
            }
        }

        Map<Long, List<CmPostLike>> likesByPost = new HashMap<>();
        for (CmPostLike l : allLikes) {
            likesByPost.computeIfAbsent(l.getPostId(), k -> new ArrayList<>()).add(l);
        }

        Map<Long, List<CmPostComment>> commentsByPost = new HashMap<>();
        for (CmPostComment c : allComments) {
            commentsByPost.computeIfAbsent(c.getPostId(), k -> new ArrayList<>()).add(c);
        }

        List<CommunityVOs.PostVO> out = new ArrayList<>(posts.size());
        for (CmPost p : posts) {
            CommunityVOs.UserBriefVO author = briefs.getOrDefault(
                    p.getAuthorId(), CommunityUserHelper.fallbackBrief(p.getAuthorId()));
            List<CmPostLike> pLikes = likesByPost.getOrDefault(p.getId(), Collections.emptyList());
            List<CmPostComment> pComments = commentsByPost.getOrDefault(p.getId(), Collections.emptyList());

            boolean likedByMe = false;
            List<CommunityVOs.PostLikerVO> likerVOs = new ArrayList<>(pLikes.size());
            for (CmPostLike l : pLikes) {
                if (currentUserId.equals(l.getUserId())) likedByMe = true;
                CommunityVOs.UserBriefVO lb = briefs.getOrDefault(
                        l.getUserId(), CommunityUserHelper.fallbackBrief(l.getUserId()));
                likerVOs.add(new CommunityVOs.PostLikerVO(l.getUserId(), lb.displayName()));
            }

            boolean classTeacher = p.getClassId() != null
                    && CommunityUserHelper.ROLE_TEACHER.equalsIgnoreCase(myRoleByClass.get(p.getClassId()));
            boolean canDeletePost = currentUserId.equals(p.getAuthorId()) || classTeacher || isAdmin;

            List<CommunityVOs.PostCommentVO> commentVOs = new ArrayList<>(pComments.size());
            for (CmPostComment c : pComments) {
                CommunityVOs.UserBriefVO ca = briefs.getOrDefault(
                        c.getAuthorId(), CommunityUserHelper.fallbackBrief(c.getAuthorId()));
                String replyName = c.getReplyToUserId() == null
                        ? null
                        : briefs.getOrDefault(c.getReplyToUserId(), CommunityUserHelper.fallbackBrief(c.getReplyToUserId())).displayName();
                boolean canDeleteComment = currentUserId.equals(c.getAuthorId())
                        || currentUserId.equals(p.getAuthorId())
                        || classTeacher
                        || isAdmin;
                commentVOs.add(new CommunityVOs.PostCommentVO(
                        c.getId(),
                        p.getId(),
                        c.getAuthorId(),
                        ca.displayName(),
                        ca.avatarUrl(),
                        c.getReplyToCommentId(),
                        c.getReplyToUserId(),
                        replyName,
                        c.getContent(),
                        canDeleteComment,
                        CommunityUserHelper.toMillis(c.getCreatedAt())
                ));
            }

            String roleTag = CommunityUserHelper.isAdminRole(author.systemRole())
                    ? "管理员"
                    : (author.systemRole() != null && author.systemRole().toUpperCase(Locale.ROOT).contains("TEACHER")
                        ? "导师" : null);

            out.add(new CommunityVOs.PostVO(
                    p.getId(),
                    p.getAuthorId(),
                    author.displayName(),
                    author.avatarUrl(),
                    roleTag,
                    p.getClassId(),
                    p.getClassId() == null ? null : classNames.get(p.getClassId()),
                    p.getVisibility() == null ? "PUBLIC" : p.getVisibility(),
                    p.getContent(),
                    CommunityUserHelper.fromJson(p.getImagesJson(), STRING_LIST_TYPE, List.of()),
                    CommunityUserHelper.fromJson(p.getTagsJson(), STRING_LIST_TYPE, List.of()),
                    pLikes.size(),
                    likedByMe,
                    likerVOs,
                    pComments.size(),
                    commentVOs,
                    canDeletePost,
                    CommunityUserHelper.toMillis(p.getCreatedAt())
            ));
        }
        return out;
    }

    private static List<String> sanitizeImages(List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        List<String> out = new ArrayList<>();
        for (String url : raw) {
            if (url == null) continue;
            String trimmed = url.trim();
            if (trimmed.isEmpty()) continue;
            if (!trimmed.startsWith("/practice/community/media/")) {
                throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "图片地址不合法，请通过站内上传接口上传");
            }
            out.add(trimmed);
            if (out.size() >= MAX_IMAGES) break;
        }
        return out;
    }

    private static List<String> sanitizeTags(List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        Set<String> set = new LinkedHashSet<>();
        for (String tag : raw) {
            if (tag == null) continue;
            String cleaned = tag.trim().replaceAll("^#+", "");
            if (cleaned.isEmpty()) continue;
            if (cleaned.length() > 24) cleaned = cleaned.substring(0, 24);
            set.add(cleaned);
            if (set.size() >= MAX_TAGS) break;
        }
        return new ArrayList<>(set);
    }
}
