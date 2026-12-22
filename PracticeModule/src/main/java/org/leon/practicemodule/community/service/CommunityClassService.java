package org.leon.practicemodule.community.service;

import org.leon.practicemodule.cache.CacheInvalidator;
import org.leon.practicemodule.cache.CacheKeys;
import org.leon.practicemodule.cache.PracticeCache;
import org.leon.practicemodule.community.mapper.CmAssignmentMapper;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CmClassroom;
import org.leon.practicemodule.community.pojo.CommunityRequests;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 班级创建、邀请码入班、公开班发现、成员角色与移出管理。 */
@Service
public class CommunityClassService {

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final Set<String> VALID_TONES = Set.of("amber", "emerald", "sky", "violet", "rose");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CmClassroomMapper classroomMapper;
    private final CmClassMemberMapper memberMapper;
    private final CmAssignmentMapper assignmentMapper;
    private final CommunityUserHelper userHelper;
    private final CommunityLeaderboardService leaderboardService;

    /** 可选注入：单测直接 new 本服务时缓存为空操作，既有测试行为不变 */
    @Autowired(required = false)
    private PracticeCache cache;

    @Autowired(required = false)
    private CacheInvalidator invalidator;

    private void onClassChanged(Long classId) {
        if (invalidator != null) {
            invalidator.onClassChanged(classId);
        }
    }

    public CommunityClassService(CmClassroomMapper classroomMapper,
                                 CmClassMemberMapper memberMapper,
                                 CmAssignmentMapper assignmentMapper,
                                 CommunityUserHelper userHelper,
                                 CommunityLeaderboardService leaderboardService) {
        this.classroomMapper = classroomMapper;
        this.memberMapper = memberMapper;
        this.assignmentMapper = assignmentMapper;
        this.userHelper = userHelper;
        this.leaderboardService = leaderboardService;
    }

    public CommunityVOs.ClassesOverviewVO listOverview(Long userId) {
        if (cache != null && userId != null) {
            CommunityVOs.ClassesOverviewVO cached = cache.get(
                    CacheKeys.classOverview(userId), CommunityVOs.ClassesOverviewVO.class);
            if (cached != null) {
                return cached;
            }
        }
        CommunityVOs.ClassesOverviewVO result = loadOverview(userId);
        if (cache != null && userId != null) {
            cache.set(CacheKeys.classOverview(userId), result, CacheKeys.DYNAMIC_TTL);
        }
        return result;
    }

    private CommunityVOs.ClassesOverviewVO loadOverview(Long userId) {
        List<CmClassMember> myMemberships = memberMapper.selectByUser(userId);
        Map<Long, String> myRoleByClass = new HashMap<>();
        List<Long> myClassIds = new ArrayList<>();
        if (myMemberships != null) {
            for (CmClassMember m : myMemberships) {
                myRoleByClass.put(m.getClassId(), m.getRole());
                myClassIds.add(m.getClassId());
            }
        }

        List<CmClassroom> myRaw = myClassIds.isEmpty()
                ? Collections.emptyList()
                : classroomMapper.selectActiveByIds(myClassIds);
        List<CmClassroom> publicRaw = classroomMapper.selectPublicClasses(30);
        if (publicRaw == null) publicRaw = Collections.emptyList();

        List<CmClassroom> discoverRaw = new ArrayList<>();
        for (CmClassroom c : publicRaw) {
            if (!myRoleByClass.containsKey(c.getId())) {
                discoverRaw.add(c);
            }
        }

        List<CmClassroom> all = new ArrayList<>(myRaw.size() + discoverRaw.size());
        all.addAll(myRaw);
        all.addAll(discoverRaw);

        Map<Long, CommunityVOs.ClassCardVO> cardMap = buildClassCards(all, myRoleByClass);

        List<CommunityVOs.ClassCardVO> myCards = new ArrayList<>(myRaw.size());
        for (CmClassroom c : myRaw) {
            CommunityVOs.ClassCardVO card = cardMap.get(c.getId());
            if (card != null) myCards.add(card);
        }
        List<CommunityVOs.ClassCardVO> discoverCards = new ArrayList<>(discoverRaw.size());
        for (CmClassroom c : discoverRaw) {
            CommunityVOs.ClassCardVO card = cardMap.get(c.getId());
            if (card != null) discoverCards.add(card);
        }
        return new CommunityVOs.ClassesOverviewVO(myCards, discoverCards);
    }

    @Transactional
    public CommunityVOs.ClassCardVO createClass(Long userId, CommunityRequests.CreateClassReq req) {
        if (req == null || req.name() == null || req.name().trim().isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请填写班级名称");
        }
        String name = req.name().trim();
        if (name.length() > 80) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "班级名称最多 80 个字符");
        }
        String desc = req.description() == null ? null : req.description().trim();
        if (desc != null && desc.length() > 300) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "班级简介最多 300 个字符");
        }
        String tone = req.coverTone() == null ? "amber" : req.coverTone().trim().toLowerCase(Locale.ROOT);
        if (!VALID_TONES.contains(tone)) {
            tone = "amber";
        }
        boolean isPublic = req.isPublic() == null || req.isPublic();

        CmClassroom clazz = new CmClassroom();
        clazz.setName(name);
        clazz.setDescription(desc == null || desc.isEmpty() ? null : desc);
        clazz.setInviteCode(generateUniqueInviteCode());
        clazz.setCoverTone(tone);
        clazz.setTeacherId(userId);
        clazz.setIsPublic(isPublic ? 1 : 0);
        clazz.setStatus(1);
        clazz.setCreatedAt(new Date());
        clazz.setUpdatedAt(new Date());
        classroomMapper.insert(clazz);

        CmClassMember creator = new CmClassMember();
        creator.setClassId(clazz.getId());
        creator.setUserId(userId);
        creator.setRole(CommunityUserHelper.ROLE_TEACHER);
        creator.setJoinedAt(new Date());
        memberMapper.insert(creator);

        onClassChanged(clazz.getId());
        Map<Long, CommunityVOs.ClassCardVO> cards = buildClassCards(
                List.of(clazz), Map.of(clazz.getId(), CommunityUserHelper.ROLE_TEACHER));
        return cards.get(clazz.getId());
    }

    @Transactional
    public CommunityVOs.ClassCardVO joinClass(Long userId, CommunityRequests.JoinClassReq req) {
        if (req == null) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请提供班级邀请码或选择公开班级");
        }
        CmClassroom target = null;
        if (req.inviteCode() != null && !req.inviteCode().trim().isEmpty()) {
            String code = req.inviteCode().trim().toUpperCase(Locale.ROOT);
            target = classroomMapper.selectByInviteCode(code);
            if (target == null) {
                throw new PracticeException(PracticeErrorCode.NOT_FOUND, "邀请码无效或班级已归档");
            }
        } else if (req.classId() != null) {
            target = userHelper.requireActiveClass(req.classId());
            if (target.getIsPublic() == null || target.getIsPublic() != 1) {
                throw new PracticeException(PracticeErrorCode.FORBIDDEN, "该班级为私密班级，请使用邀请码加入");
            }
        } else {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请填写邀请码或指定要加入的班级");
        }

        CmClassMember existing = memberMapper.selectOne(target.getId(), userId);
        String role = CommunityUserHelper.ROLE_STUDENT;
        if (existing == null) {
            CmClassMember m = new CmClassMember();
            m.setClassId(target.getId());
            m.setUserId(userId);
            m.setRole(role);
            m.setJoinedAt(new Date());
            memberMapper.insert(m);
        } else {
            role = existing.getRole();
        }

        onClassChanged(target.getId());
        Map<Long, CommunityVOs.ClassCardVO> cards = buildClassCards(
                List.of(target), Map.of(target.getId(), role));
        return cards.get(target.getId());
    }

    public CommunityVOs.ClassDetailVO getClassDetail(Long userId, Long classId) {
        // 详情含 myRole / 私密班可见性判定，key 必须带 userId
        String key = CacheKeys.CLASS_DETAIL + classId + ":" + userId;
        if (cache != null) {
            CommunityVOs.ClassDetailVO cached = cache.get(key, CommunityVOs.ClassDetailVO.class);
            if (cached != null) {
                return cached;
            }
        }
        CommunityVOs.ClassDetailVO result = loadClassDetail(userId, classId);
        if (cache != null) {
            cache.set(key, result, CacheKeys.DYNAMIC_TTL);
        }
        return result;
    }

    private CommunityVOs.ClassDetailVO loadClassDetail(Long userId, Long classId) {
        CmClassroom clazz = userHelper.requireActiveClass(classId);
        CmClassMember me = memberMapper.selectOne(classId, userId);
        if (me == null && (clazz.getIsPublic() == null || clazz.getIsPublic() != 1) && !userHelper.isSystemAdmin(userId)) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "仅班级成员可查看私密班级详情");
        }
        Map<Long, String> myRole = me == null ? Collections.emptyMap() : Map.of(classId, me.getRole());
        CommunityVOs.ClassCardVO info = buildClassCards(List.of(clazz), myRole).get(classId);

        List<CmClassMember> members = memberMapper.selectByClass(classId);
        if (members == null) members = Collections.emptyList();

        // 复用本周排行榜聚合结果，一次性带出成员的本周刷题/学习时长与工牌等级
        CommunityVOs.LeaderboardVO weekBoard = leaderboardService.buildBoardForMembers(
                classId, userId, members, "study", "week");
        Map<Long, CommunityVOs.LeaderboardEntryVO> statsByUser = new HashMap<>();
        for (CommunityVOs.LeaderboardEntryVO e : weekBoard.entries()) {
            statsByUser.put(e.userId(), e);
        }

        List<Long> memberIds = members.stream().map(CmClassMember::getUserId).toList();
        Map<Long, CommunityVOs.UserBriefVO> briefs = userHelper.loadUserBriefs(memberIds);

        List<CommunityVOs.ClassMemberVO> memberVOs = new ArrayList<>(members.size());
        for (CmClassMember m : members) {
            CommunityVOs.UserBriefVO b = briefs.getOrDefault(m.getUserId(), CommunityUserHelper.fallbackBrief(m.getUserId()));
            CommunityVOs.LeaderboardEntryVO st = statsByUser.get(m.getUserId());
            memberVOs.add(new CommunityVOs.ClassMemberVO(
                    m.getUserId(),
                    b.username(),
                    b.displayName(),
                    b.avatarUrl(),
                    m.getRole(),
                    st == null ? 0L : st.drillDurationSeconds(),
                    st == null ? 0L : st.studyDurationSeconds(),
                    st == null ? 0L : st.answeredCount(),
                    st == null ? 0.0 : st.accuracyRate(),
                    st == null ? "D-" : st.badgeTier(),
                    CommunityUserHelper.toMillis(m.getJoinedAt())
            ));
        }

        return new CommunityVOs.ClassDetailVO(
                info,
                memberVOs,
                weekBoard.totalDrillDurationSeconds(),
                weekBoard.totalStudyDurationSeconds()
        );
    }

    @Transactional
    public void leaveClass(Long userId, Long classId) {
        CmClassMember me = userHelper.requireMember(classId, userId);
        if (CommunityUserHelper.ROLE_TEACHER.equalsIgnoreCase(me.getRole())) {
            int teachers = memberMapper.countTeachers(classId);
            if (teachers <= 1) {
                throw new PracticeException(PracticeErrorCode.CONFLICT, "你是本班唯一老师，请先将其他成员设为老师后再退出");
            }
        }
        memberMapper.deleteMember(classId, userId);
        onClassChanged(classId);
    }

    @Transactional
    public void updateMemberRole(Long userId, Long classId, Long targetUserId, CommunityRequests.UpdateMemberRoleReq req) {
        userHelper.requireTeacher(classId, userId);
        if (req == null || req.role() == null) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请指定目标角色");
        }
        String role = req.role().trim().toUpperCase(Locale.ROOT);
        if (!CommunityUserHelper.ROLE_TEACHER.equals(role) && !CommunityUserHelper.ROLE_STUDENT.equals(role)) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "角色仅支持 TEACHER 或 STUDENT");
        }
        CmClassMember target = memberMapper.selectOne(classId, targetUserId);
        if (target == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "该用户不在本班级中");
        }
        if (CommunityUserHelper.ROLE_STUDENT.equals(role)
                && CommunityUserHelper.ROLE_TEACHER.equalsIgnoreCase(target.getRole())
                && memberMapper.countTeachers(classId) <= 1) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "班级至少需要保留一位老师");
        }
        memberMapper.updateRole(classId, targetUserId, role);
        onClassChanged(classId);
    }

    @Transactional
    public void removeMember(Long userId, Long classId, Long targetUserId) {
        userHelper.requireTeacher(classId, userId);
        if (userId.equals(targetUserId)) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "不能移除自己，请使用退出班级功能");
        }
        CmClassMember target = memberMapper.selectOne(classId, targetUserId);
        if (target == null) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "该成员不存在");
        }
        if (CommunityUserHelper.ROLE_TEACHER.equalsIgnoreCase(target.getRole())
                && memberMapper.countTeachers(classId) <= 1) {
            throw new PracticeException(PracticeErrorCode.CONFLICT, "不能移除班级唯一老师");
        }
        memberMapper.deleteMember(classId, targetUserId);
        onClassChanged(classId);
    }

    private Map<Long, CommunityVOs.ClassCardVO> buildClassCards(List<CmClassroom> classes,
                                                                Map<Long, String> myRoleByClass) {
        if (classes == null || classes.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> classIds = new LinkedHashSet<>();
        Set<Long> teacherIds = new LinkedHashSet<>();
        for (CmClassroom c : classes) {
            classIds.add(c.getId());
            if (c.getTeacherId() != null) teacherIds.add(c.getTeacherId());
        }

        Map<Long, Integer> memberCounts = new HashMap<>();
        List<CmClassMemberMapper.ClassCountRow> mRows = memberMapper.countByClassIds(classIds);
        if (mRows != null) {
            for (CmClassMemberMapper.ClassCountRow r : mRows) {
                memberCounts.put(r.classId(), r.cnt());
            }
        }

        Map<Long, Integer> assignCounts = new HashMap<>();
        List<CmAssignmentMapper.ClassCountRow> aRows = assignmentMapper.countByClassIds(classIds);
        if (aRows != null) {
            for (CmAssignmentMapper.ClassCountRow r : aRows) {
                assignCounts.put(r.classId(), r.cnt());
            }
        }

        Map<Long, CommunityVOs.UserBriefVO> teachers = userHelper.loadUserBriefs(teacherIds);
        Map<Long, CommunityVOs.ClassCardVO> out = new HashMap<>();
        for (CmClassroom c : classes) {
            CommunityVOs.UserBriefVO t = teachers.getOrDefault(
                    c.getTeacherId(), CommunityUserHelper.fallbackBrief(c.getTeacherId()));
            String role = myRoleByClass.get(c.getId());
            boolean joined = role != null;
            out.put(c.getId(), new CommunityVOs.ClassCardVO(
                    c.getId(),
                    c.getName(),
                    c.getDescription(),
                    // 非成员不暴露私密邀请码，公开班已加入后或创建者可见完整邀请码
                    joined ? c.getInviteCode() : null,
                    c.getCoverTone() == null ? "amber" : c.getCoverTone(),
                    c.getIsPublic() != null && c.getIsPublic() == 1,
                    c.getTeacherId(),
                    t.displayName(),
                    t.avatarUrl(),
                    memberCounts.getOrDefault(c.getId(), 0),
                    assignCounts.getOrDefault(c.getId(), 0),
                    role,
                    joined,
                    CommunityUserHelper.toMillis(c.getCreatedAt())
            ));
        }
        return out;
    }

    private String generateUniqueInviteCode() {
        for (int attempt = 0; attempt < 16; attempt++) {
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            }
            String code = sb.toString();
            if (classroomMapper.countByInviteCode(code) == 0) {
                return code;
            }
        }
        throw new IllegalStateException("无法生成唯一班级邀请码，请稍后重试");
    }
}
