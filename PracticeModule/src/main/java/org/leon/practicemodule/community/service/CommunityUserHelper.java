package org.leon.practicemodule.community.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.leon.practicemodule.community.mapper.CmClassMemberMapper;
import org.leon.practicemodule.community.mapper.CmClassroomMapper;
import org.leon.practicemodule.community.mapper.CommunityUserReadMapper;
import org.leon.practicemodule.community.pojo.CmClassMember;
import org.leon.practicemodule.community.pojo.CmClassroom;
import org.leon.practicemodule.community.pojo.vo.CommunityVOs;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 圈子模块共享工具：批量用户档案解析、班级身份权限校验与 JSON 编解码。 */
@Component
public class CommunityUserHelper {

    public static final String ROLE_TEACHER = "TEACHER";
    public static final String ROLE_STUDENT = "STUDENT";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CommunityUserReadMapper userReadMapper;
    private final CmClassroomMapper classroomMapper;
    private final CmClassMemberMapper memberMapper;

    public CommunityUserHelper(CommunityUserReadMapper userReadMapper,
                               CmClassroomMapper classroomMapper,
                               CmClassMemberMapper memberMapper) {
        this.userReadMapper = userReadMapper;
        this.classroomMapper = classroomMapper;
        this.memberMapper = memberMapper;
    }

    public Map<Long, CommunityVOs.UserBriefVO> loadUserBriefs(Collection<Long> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : rawIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        List<CommunityUserReadMapper.UserBriefRow> rows = userReadMapper.selectBriefByIds(ids);
        Map<Long, CommunityVOs.UserBriefVO> map = new HashMap<>();
        if (rows != null) {
            for (CommunityUserReadMapper.UserBriefRow row : rows) {
                if (row == null || row.userId() == null) continue;
                map.put(row.userId(), toBrief(row));
            }
        }
        return map;
    }

    public CommunityVOs.UserBriefVO loadUserBrief(Long userId) {
        if (userId == null) {
            return fallbackBrief(0L);
        }
        CommunityUserReadMapper.UserBriefRow row = userReadMapper.selectBriefById(userId);
        return row == null ? fallbackBrief(userId) : toBrief(row);
    }

    public boolean isSystemAdmin(Long userId) {
        CommunityVOs.UserBriefVO brief = loadUserBrief(userId);
        return isAdminRole(brief.systemRole());
    }

    public static boolean isAdminRole(String roleId) {
        if (roleId == null) return false;
        String up = roleId.trim().toUpperCase(Locale.ROOT);
        return up.contains("ADMIN") || "0".equals(up);
    }

    public static CommunityVOs.UserBriefVO toBrief(CommunityUserReadMapper.UserBriefRow row) {
        String username = row.username() != null && !row.username().isBlank()
                ? row.username().trim()
                : ("user_" + row.userId());
        String display = row.nickname() != null && !row.nickname().isBlank()
                ? row.nickname().trim()
                : username;
        return new CommunityVOs.UserBriefVO(
                row.userId(),
                username,
                display,
                row.avatarUrl(),
                row.roleId() == null ? "USER" : row.roleId()
        );
    }

    public static CommunityVOs.UserBriefVO fallbackBrief(Long userId) {
        String name = "学员#" + (userId == null ? 0 : userId);
        return new CommunityVOs.UserBriefVO(userId, name, name, null, "USER");
    }

    public CmClassroom requireActiveClass(Long classId) {
        if (classId == null || classId <= 0) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "班级ID不合法");
        }
        CmClassroom clazz = classroomMapper.selectById(classId);
        if (clazz == null || clazz.getStatus() == null || clazz.getStatus() != 1) {
            throw new PracticeException(PracticeErrorCode.NOT_FOUND, "班级不存在或已归档");
        }
        return clazz;
    }

    public CmClassMember requireMember(Long classId, Long userId) {
        requireActiveClass(classId);
        CmClassMember member = memberMapper.selectOne(classId, userId);
        if (member == null) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "请先加入该班级后再操作");
        }
        return member;
    }

    public CmClassMember requireTeacher(Long classId, Long userId) {
        CmClassMember member = requireMember(classId, userId);
        if (!ROLE_TEACHER.equalsIgnoreCase(member.getRole()) && !isSystemAdmin(userId)) {
            throw new PracticeException(PracticeErrorCode.FORBIDDEN, "仅本班老师可执行该操作");
        }
        return member;
    }

    public boolean canManageClass(Long classId, Long userId) {
        if (classId == null || userId == null) return false;
        CmClassMember member = memberMapper.selectOne(classId, userId);
        return (member != null && ROLE_TEACHER.equalsIgnoreCase(member.getRole())) || isSystemAdmin(userId);
    }

    public static Long toMillis(Date date) {
        return date == null ? null : date.getTime();
    }

    public static double accuracy(long correct, long total) {
        if (total <= 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(Math.max(0L, correct))
                .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
                .doubleValue();
    }

    public static String toJson(Object value) {
        if (value == null) return null;
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "JSON 序列化失败");
        }
    }

    public static <T> T fromJson(String json, TypeReference<T> typeRef, T fallback) {
        if (json == null || json.isBlank()) {
            return fallback;
        }
        try {
            T parsed = MAPPER.readValue(json, typeRef);
            return parsed == null ? fallback : parsed;
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
