package org.leon.practicemodule.community.service;

import org.leon.practicemodule.community.mapper.CmWallNoteLikeMapper;
import org.leon.practicemodule.community.mapper.CmWallNoteMapper;
import org.leon.practicemodule.community.mapper.CmWallNoteReplyMapper;
import org.leon.practicemodule.community.mapper.CmWallNoteReportMapper;
import org.leon.practicemodule.community.pojo.CmWallNote;
import org.leon.practicemodule.community.pojo.CmWallNoteLike;
import org.leon.practicemodule.community.pojo.CmWallNoteReply;
import org.leon.practicemodule.community.pojo.CmWallNoteReport;
import org.leon.practicemodule.community.pojo.WallRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.community.pojo.vo.WallVOs;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 无限画布留言墙核心业务（类似 ExamCraft 无限网格便签墙）：
 * - 便签自由坐标定位 + 螺旋避让自动落点 + 纸张微倾角
 * - 6 种粉彩纸色 + 精选金边卡片 + 里程碑纪念卡片
 * - 点赞、楼中楼回复、匿名发签、拖动归位、幂等举报、管理员精选管理
 */
@Service
public class MessageWallService {

    public static final int MAX_NOTES_LOAD = 600;
    public static final int WORLD_BOUND = 6000;
    public static final int MAX_CONTENT_LEN = 600;
    public static final int MAX_REPLY_LEN = 500;
    private static final Set<String> ALLOWED_COLORS = Set.of(
            "yellow", "purple", "pink", "blue", "orange", "green");
    private static final Set<String> ALLOWED_STYLES = Set.of("NORMAL", "FEATURED", "MILESTONE");

    private final CmWallNoteMapper noteMapper;
    private final CmWallNoteLikeMapper likeMapper;
    private final CmWallNoteReplyMapper replyMapper;
    private final CmWallNoteReportMapper reportMapper;
    private final CommunityUserHelper userHelper;

    public MessageWallService(CmWallNoteMapper noteMapper,
                              CmWallNoteLikeMapper likeMapper,
                              CmWallNoteReplyMapper replyMapper,
                              CmWallNoteReportMapper reportMapper,
                              CommunityUserHelper userHelper) {
        this.noteMapper = noteMapper;
        this.likeMapper = likeMapper;
        this.replyMapper = replyMapper;
        this.reportMapper = reportMapper;
        this.userHelper = userHelper;
    }

    public WallVOs.WallOverviewVO listNotes(Long userId) {
        boolean isAdmin = userHelper.isSystemAdmin(userId);
        List<CmWallNote> raw = noteMapper.selectActiveNotes(MAX_NOTES_LOAD);
        if (raw == null || raw.isEmpty()) {
            return new WallVOs.WallOverviewVO(List.of(), 0, List.of(), isAdmin);
        }

        Set<Long> authorIds = new LinkedHashSet<>();
        for (CmWallNote n : raw) {
            if (n.getAuthorId() != null && n.getAuthorId() > 0 && !isTrue(n.getAnonymous())) {
                authorIds.add(n.getAuthorId());
            }
        }
        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(authorIds);

        Set<Long> likedIds = new HashSet<>();
        List<Long> likedList = likeMapper.selectLikedNoteIds(userId);
        if (likedList != null) likedIds.addAll(likedList);

        Set<Long> reportedIds = new HashSet<>();
        List<Long> reportedList = reportMapper.selectReportedNoteIds(userId);
        if (reportedList != null) reportedIds.addAll(reportedList);

        List<WallVOs.WallNoteVO> out = new ArrayList<>(raw.size());
        List<Long> featuredIds = new ArrayList<>();
        for (CmWallNote n : raw) {
            WallVOs.WallNoteVO vo = toNoteVO(n, userId, isAdmin, briefs, likedIds, reportedIds);
            out.add(vo);
            if (vo.featured()) {
                featuredIds.add(vo.id());
            }
        }
        return new WallVOs.WallOverviewVO(out, out.size(), featuredIds, isAdmin);
    }

    @Transactional
    public WallVOs.WallNoteVO createNote(Long userId, WallRequests.CreateNoteReq req) {
        if (req == null || req.content() == null || req.content().trim().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请写下你想留在墙上的话");
        }
        String content = req.content().trim();
        if (content.length() > MAX_CONTENT_LEN) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "便签正文不能超过 " + MAX_CONTENT_LEN + " 字");
        }

        boolean isAdmin = userHelper.isSystemAdmin(userId);
        String color = normalizeColor(req.color());
        boolean anonymous = Boolean.TRUE.equals(req.anonymous());
        String alias = null;
        if (anonymous) {
            String rawAlias = req.anonymousName() == null ? "" : req.anonymousName().trim();
            alias = rawAlias.isEmpty() ? "匿名学友" : rawAlias.substring(0, Math.min(rawAlias.length(), 24));
        }

        String cardStyle = "NORMAL";
        int featured = 0;
        if (isAdmin && req.cardStyle() != null) {
            String st = req.cardStyle().trim().toUpperCase(Locale.ROOT);
            if (ALLOWED_STYLES.contains(st)) {
                cardStyle = st;
                if ("FEATURED".equals(st)) {
                    featured = 1;
                }
            }
        }

        int posX;
        int posY;
        if (req.posX() != null && req.posY() != null) {
            posX = clampCoord(req.posX());
            posY = clampCoord(req.posY());
        } else {
            int[] slot = pickSpiralSlot(noteMapper.selectActiveNotes(200));
            posX = slot[0];
            posY = slot[1];
        }

        double rot = randomRotation();
        Date now = new Date();

        CmWallNote note = new CmWallNote();
        note.setAuthorId(userId);
        note.setAuthorAlias(alias);
        note.setContent(content);
        note.setColor(color);
        note.setPosX(posX);
        note.setPosY(posY);
        note.setRotation(BigDecimal.valueOf(rot).setScale(2, RoundingMode.HALF_UP));
        note.setCardStyle(cardStyle);
        note.setFeatured(featured);
        note.setAnonymous(anonymous ? 1 : 0);
        note.setLikeCount(0);
        note.setReplyCount(0);
        note.setReportCount(0);
        note.setStatus(1);
        note.setCreatedAt(now);
        note.setUpdatedAt(now);
        noteMapper.insert(note);

        Map<Long, CommunityVOs.UserBriefVO> briefs = anonymous
                ? Map.of()
                : userHelper.loadUserBriefs(List.of(userId));
        return toNoteVO(note, userId, isAdmin, briefs, Set.of(), Set.of());
    }

    @Transactional
    public WallVOs.WallNoteVO moveNote(Long userId, Long noteId, WallRequests.MoveNoteReq req) {
        if (req == null || req.posX() == null || req.posY() == null) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请提供目标坐标");
        }
        CmWallNote note = requireActiveNote(noteId);
        boolean isAdmin = userHelper.isSystemAdmin(userId);
        if (!isAdmin && !userId.equals(note.getAuthorId())) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "只能拖动调整自己贴出的便签位置");
        }
        int x = clampCoord(req.posX());
        int y = clampCoord(req.posY());
        noteMapper.updatePosition(noteId, x, y);
        note.setPosX(x);
        note.setPosY(y);

        Map<Long, CommunityVOs.UserBriefVO> briefs = (note.getAuthorId() != null && note.getAuthorId() > 0 && !isTrue(note.getAnonymous()))
                ? userHelper.loadUserBriefs(List.of(note.getAuthorId()))
                : Map.of();
        Set<Long> liked = likeMapper.selectOne(noteId, userId) != null ? Set.of(noteId) : Set.of();
        Set<Long> reported = reportMapper.selectOne(noteId, userId) != null ? Set.of(noteId) : Set.of();
        return toNoteVO(note, userId, isAdmin, briefs, liked, reported);
    }

    @Transactional
    public WallVOs.WallLikeVO toggleLike(Long userId, Long noteId) {
        CmWallNote note = requireActiveNote(noteId);
        CmWallNoteLike existing = likeMapper.selectOne(noteId, userId);
        boolean liked;
        int nextCount;
        if (existing != null) {
            likeMapper.deleteOne(noteId, userId);
            noteMapper.adjustLikeCount(noteId, -1);
            liked = false;
            nextCount = Math.max(0, (note.getLikeCount() == null ? 0 : note.getLikeCount()) - 1);
        } else {
            CmWallNoteLike like = new CmWallNoteLike();
            like.setNoteId(noteId);
            like.setUserId(userId);
            like.setCreatedAt(new Date());
            likeMapper.insert(like);
            noteMapper.adjustLikeCount(noteId, 1);
            liked = true;
            nextCount = (note.getLikeCount() == null ? 0 : note.getLikeCount()) + 1;
        }
        return new WallVOs.WallLikeVO(noteId, liked, nextCount);
    }

    public List<WallVOs.WallReplyVO> listReplies(Long userId, Long noteId) {
        CmWallNote note = requireActiveNote(noteId);
        boolean isAdmin = userHelper.isSystemAdmin(userId);
        List<CmWallNoteReply> raw = replyMapper.selectByNoteId(noteId);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<Long> uids = new LinkedHashSet<>();
        for (CmWallNoteReply r : raw) {
            if (r.getAuthorId() != null) uids.add(r.getAuthorId());
            if (r.getReplyToUserId() != null) uids.add(r.getReplyToUserId());
        }
        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(uids);

        List<WallVOs.WallReplyVO> list = new ArrayList<>(raw.size());
        for (CmWallNoteReply r : raw) {
            CommunityVOs.UserBriefVO author = briefs.getOrDefault(r.getAuthorId(),
                    CommunityUserHelper.fallbackBrief(r.getAuthorId()));
            String replyToName = null;
            if (r.getReplyToUserId() != null) {
                CommunityVOs.UserBriefVO target = briefs.getOrDefault(r.getReplyToUserId(),
                        CommunityUserHelper.fallbackBrief(r.getReplyToUserId()));
                replyToName = target.displayName();
            }
            boolean canDel = isAdmin || userId.equals(r.getAuthorId()) || userId.equals(note.getAuthorId());
            list.add(new WallVOs.WallReplyVO(
                    r.getId(),
                    r.getNoteId(),
                    r.getAuthorId(),
                    author.displayName(),
                    author.avatarUrl(),
                    r.getReplyToReplyId(),
                    r.getReplyToUserId(),
                    replyToName,
                    r.getContent(),
                    canDel,
                    CommunityUserHelper.toMillis(r.getCreatedAt())
            ));
        }
        return list;
    }

    @Transactional
    public WallVOs.WallReplyVO addReply(Long userId, Long noteId, WallRequests.CreateReplyReq req) {
        requireActiveNote(noteId);
        if (req == null || req.content() == null || req.content().trim().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请输入回复内容");
        }
        String text = req.content().trim();
        if (text.length() > MAX_REPLY_LEN) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "回复内容不能超过 " + MAX_REPLY_LEN + " 字");
        }

        Long replyToId = req.replyToReplyId();
        Long replyToUserId = null;
        if (replyToId != null) {
            CmWallNoteReply parent = replyMapper.selectById(replyToId);
            if (parent != null && noteId.equals(parent.getNoteId())) {
                replyToUserId = parent.getAuthorId();
            } else {
                replyToId = null;
            }
        }

        CmWallNoteReply reply = new CmWallNoteReply();
        reply.setNoteId(noteId);
        reply.setAuthorId(userId);
        reply.setReplyToReplyId(replyToId);
        reply.setReplyToUserId(replyToUserId);
        reply.setContent(text);
        reply.setCreatedAt(new Date());
        replyMapper.insert(reply);
        noteMapper.adjustReplyCount(noteId, 1);

        Set<Long> uids = new LinkedHashSet<>();
        uids.add(userId);
        if (replyToUserId != null) uids.add(replyToUserId);
        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(uids);

        CommunityVOs.UserBriefVO author = briefs.getOrDefault(userId, CommunityUserHelper.fallbackBrief(userId));
        String replyToName = replyToUserId == null
                ? null
                : briefs.getOrDefault(replyToUserId, CommunityUserHelper.fallbackBrief(replyToUserId)).displayName();

        return new WallVOs.WallReplyVO(
                reply.getId(),
                noteId,
                userId,
                author.displayName(),
                author.avatarUrl(),
                replyToId,
                replyToUserId,
                replyToName,
                text,
                true,
                CommunityUserHelper.toMillis(reply.getCreatedAt())
        );
    }

    @Transactional
    public void deleteReply(Long userId, Long replyId) {
        CmWallNoteReply reply = replyMapper.selectById(replyId);
        if (reply == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "回复不存在");
        }
        CmWallNote note = noteMapper.selectById(reply.getNoteId());
        boolean isAdmin = userHelper.isSystemAdmin(userId);
        boolean isNoteOwner = note != null && userId.equals(note.getAuthorId());
        if (!isAdmin && !userId.equals(reply.getAuthorId()) && !isNoteOwner) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "无权删除该条回复");
        }
        replyMapper.deleteById(replyId);
        if (reply.getNoteId() != null) {
            noteMapper.adjustReplyCount(reply.getNoteId(), -1);
        }
    }

    @Transactional
    public WallVOs.WallNoteVO toggleFeatured(Long userId, Long noteId, WallRequests.ToggleFeaturedReq req) {
        if (!userHelper.isSystemAdmin(userId)) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "仅管理员可设置精选便签");
        }
        CmWallNote note = requireActiveNote(noteId);
        boolean nextFeatured = req != null && req.featured() != null
                ? req.featured()
                : !isTrue(note.getFeatured());

        String nextStyle;
        if (req != null && req.cardStyle() != null
                && ALLOWED_STYLES.contains(req.cardStyle().trim().toUpperCase(Locale.ROOT))) {
            nextStyle = req.cardStyle().trim().toUpperCase(Locale.ROOT);
        } else {
            nextStyle = nextFeatured ? "FEATURED" : "NORMAL";
        }

        noteMapper.updateFeatured(noteId, nextFeatured ? 1 : 0, nextStyle);
        note.setFeatured(nextFeatured ? 1 : 0);
        note.setCardStyle(nextStyle);

        Map<Long, CommunityVOs.UserBriefVO> briefs = (note.getAuthorId() != null && note.getAuthorId() > 0 && !isTrue(note.getAnonymous()))
                ? userHelper.loadUserBriefs(List.of(note.getAuthorId()))
                : Map.of();
        Set<Long> liked = likeMapper.selectOne(noteId, userId) != null ? Set.of(noteId) : Set.of();
        Set<Long> reported = reportMapper.selectOne(noteId, userId) != null ? Set.of(noteId) : Set.of();
        return toNoteVO(note, userId, true, briefs, liked, reported);
    }

    @Transactional
    public WallVOs.WallReportVO reportNote(Long userId, Long noteId, WallRequests.ReportNoteReq req) {
        CmWallNote note = requireActiveNote(noteId);
        String reason = req == null || req.reason() == null || req.reason().trim().isEmpty()
                ? "不当内容"
                : req.reason().trim();
        if (reason.length() > 160) {
            reason = reason.substring(0, 160);
        }
        CmWallNoteReport existing = reportMapper.selectOne(noteId, userId);
        int count = note.getReportCount() == null ? 0 : note.getReportCount();
        if (existing == null) {
            CmWallNoteReport report = new CmWallNoteReport();
            report.setNoteId(noteId);
            report.setReporterId(userId);
            report.setReason(reason);
            report.setCreatedAt(new Date());
            reportMapper.insert(report);
            noteMapper.incrementReportCount(noteId);
            count++;
        }
        return new WallVOs.WallReportVO(noteId, true, count);
    }

    @Transactional
    public void deleteNote(Long userId, Long noteId) {
        CmWallNote note = requireActiveNote(noteId);
        boolean isAdmin = userHelper.isSystemAdmin(userId);
        if (!isAdmin && !userId.equals(note.getAuthorId())) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "只能删除自己贴出的便签");
        }
        noteMapper.softDelete(noteId);
    }

    /** 首次启动且留言墙为空时，写入 8 张温馨初始化便签（含 2 张精选与 1 张纪念卡），让无限画布初次进入即生动充实。 */
    public void seedStarterNotesIfEmpty() {
        if (noteMapper.countAllNotes() > 0) {
            return;
        }
        Date now = new Date();
        Object[][] seeds = new Object[][] {
                {"EZ-Up 社区", "欢迎来到 EZ-Up 无限留言墙 ✨\n\n拖拽画布探索大家的故事，滚轮自由缩放，双击空白处就能随时贴上一张彩色便签！无论是备考许愿、刷题感悟还是给同伴加油，都欢迎留在这里。", "yellow", -40, -140, -1.8, "FEATURED", 1, 28},
                {"刷题搭子", "半夜刷完第 100 道算法与并发题！每次卡壳就来看一眼大家写下的话，感觉自己不是一个人在熬夜，明天继续冲！💪", "orange", -310, -190, -3.4, "NORMAL", 0, 19},
                {"上岸许愿机", "我想追回那个曾经被寄予厚望的自己。\n今年一定稳稳上岸，拿满理想 Offer！🎯", "green", -270, 95, 2.6, "NORMAL", 0, 34},
                {"EZ-Up 周年纪念", "陪伴大家走过无数个刷题与冲刺的深夜 🕯️\n愿每一道啃下来的难题，最终都化作考场上从容落笔的底气。星光不负赶路人，我们顶峰相见！", "yellow", 240, -90, 1.5, "MILESTONE", 1, 42},
                {"Java 架构练习生", "今天终于把线程池核心参数和拒绝策略彻底理顺了！顺便推荐去班级圈子打卡学习时长，看着排行榜真的好有动力哈哈～", "blue", 260, 165, -2.9, "NORMAL", 0, 15},
                {"考研倒计时", "每天早起背书 + 晚上刷 30 题错题本清零，坚持第 21 天！给看到这张便签的你送一份好运 🍀", "pink", -20, 210, 3.8, "NORMAL", 0, 23},
                {"算法小透明", "动态规划状态转移方程原来画张表就一眼看懂了，感谢 AI 助手一步步拆解思考过程，真香！", "purple", -540, -25, 4.1, "NORMAL", 0, 12},
                {"清晨图书馆", "早安！在窗口晒着太阳刷题的感觉太棒了，祝愿所有刷到这张便签的同学今天都能一题秒过！☀️", "green", 500, -210, -4.2, "NORMAL", 0, 17}
        };
        for (int i = 0; i < seeds.length; i++) {
            Object[] row = seeds[i];
            CmWallNote n = new CmWallNote();
            n.setAuthorId(0L);
            n.setAuthorAlias((String) row[0]);
            n.setContent((String) row[1]);
            n.setColor((String) row[2]);
            n.setPosX((Integer) row[3]);
            n.setPosY((Integer) row[4]);
            n.setRotation(BigDecimal.valueOf((Double) row[5]).setScale(2, RoundingMode.HALF_UP));
            n.setCardStyle((String) row[6]);
            n.setFeatured((Integer) row[7]);
            n.setAnonymous(0);
            n.setLikeCount((Integer) row[8]);
            n.setReplyCount(0);
            n.setReportCount(0);
            n.setStatus(1);
            Date ts = new Date(now.getTime() - (long) (seeds.length - i) * 3600_000L * 6);
            n.setCreatedAt(ts);
            n.setUpdatedAt(ts);
            noteMapper.insert(n);
        }
    }

    private CmWallNote requireActiveNote(Long noteId) {
        if (noteId == null || noteId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "便签ID不合法");
        }
        CmWallNote note = noteMapper.selectById(noteId);
        if (note == null || note.getStatus() == null || note.getStatus() != 1) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "便签不存在或已被删除");
        }
        return note;
    }

    private WallVOs.WallNoteVO toNoteVO(CmWallNote n,
                                        Long viewerId,
                                        boolean isAdmin,
                                        Map<Long, CommunityVOs.UserBriefVO> briefs,
                                        Set<Long> likedIds,
                                        Set<Long> reportedIds) {
        boolean anon = isTrue(n.getAnonymous());
        String authorName;
        String avatarUrl;
        Long publicAuthorId;

        if (anon) {
            authorName = n.getAuthorAlias() != null && !n.getAuthorAlias().isBlank()
                    ? n.getAuthorAlias()
                    : "匿名学友";
            avatarUrl = null;
            publicAuthorId = 0L;
        } else if (n.getAuthorId() == null || n.getAuthorId() <= 0) {
            authorName = n.getAuthorAlias() != null && !n.getAuthorAlias().isBlank()
                    ? n.getAuthorAlias()
                    : "EZ-Up 社区";
            avatarUrl = null;
            publicAuthorId = 0L;
        } else {
            CommunityVOs.UserBriefVO b = briefs.getOrDefault(
                    n.getAuthorId(), CommunityUserHelper.fallbackBrief(n.getAuthorId()));
            authorName = b.displayName();
            avatarUrl = b.avatarUrl();
            publicAuthorId = n.getAuthorId();
        }

        boolean isOwner = viewerId != null && viewerId.equals(n.getAuthorId());
        return new WallVOs.WallNoteVO(
                n.getId(),
                publicAuthorId,
                authorName,
                avatarUrl,
                anon,
                n.getContent(),
                normalizeColor(n.getColor()),
                n.getPosX() == null ? 0 : n.getPosX(),
                n.getPosY() == null ? 0 : n.getPosY(),
                n.getRotation() == null ? 0.0 : n.getRotation().doubleValue(),
                n.getCardStyle() == null ? "NORMAL" : n.getCardStyle(),
                isTrue(n.getFeatured()),
                n.getLikeCount() == null ? 0 : n.getLikeCount(),
                likedIds.contains(n.getId()),
                n.getReplyCount() == null ? 0 : n.getReplyCount(),
                reportedIds.contains(n.getId()),
                isOwner || isAdmin,
                isOwner || isAdmin,
                CommunityUserHelper.toMillis(n.getCreatedAt())
        );
    }

    /** 阿基米德螺旋落点：在中心向外自动找一个不与已有便签严重重叠的位置。 */
    public static int[] pickSpiralSlot(List<CmWallNote> existing) {
        List<CmWallNote> list = existing == null ? List.of() : existing;
        final int minDx = 235;
        final int minDy = 205;
        for (int step = 0; step < 360; step++) {
            double angle = step * 0.68;
            double radius = step == 0 ? 0 : 120 + step * 16.5;
            int candX = clampCoord((int) Math.round(Math.cos(angle) * radius));
            int candY = clampCoord((int) Math.round(Math.sin(angle) * radius));
            boolean collides = false;
            for (CmWallNote n : list) {
                int nx = n.getPosX() == null ? 0 : n.getPosX();
                int ny = n.getPosY() == null ? 0 : n.getPosY();
                if (Math.abs(nx - candX) < minDx && Math.abs(ny - candY) < minDy) {
                    collides = true;
                    break;
                }
            }
            if (!collides) {
                return new int[] {candX, candY};
            }
        }
        return new int[] {
                ThreadLocalRandom.current().nextInt(-1600, 1601),
                ThreadLocalRandom.current().nextInt(-1200, 1201)
        };
    }

    private static String normalizeColor(String raw) {
        if (raw == null) return "yellow";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return ALLOWED_COLORS.contains(lower) ? lower : "yellow";
    }

    private static int clampCoord(int val) {
        return Math.max(-WORLD_BOUND, Math.min(WORLD_BOUND, val));
    }

    private static double randomRotation() {
        return ThreadLocalRandom.current().nextDouble(-4.6, 4.6);
    }

    private static boolean isTrue(Integer v) {
        return v != null && v == 1;
    }
}
