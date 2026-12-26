package org.leon.aimodule.chat.provider;

import org.leon.aimodule.chat.exception.ChatForbiddenException;
import org.leon.aimodule.rag.config.RagProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 公共 AI 配置的权威管理员闸门：
 * 1. 基于网关注入的 X-User-Name / X-User-Id 实时查 users_dev.RoleId，绝不信任客户端传参；
 * 2. 判定规则与全站 CommunityUserHelper / 前端 useAuthStore().isAdmin 保持一致：RoleId 为 "0" 或包含 "ADMIN"；
 * 3. 同时兼容 rag.admin-names 显式管理员名单（便于测试或运维应急授权）。
 */
@Component
public class AiAdminGuard {

    static final String FORBIDDEN_MESSAGE = "仅管理员可配置公共 AI 服务";

    private final AiUserRoleMapper roleMapper;
    private final Set<String> adminNames;

    public AiAdminGuard(AiUserRoleMapper roleMapper, @Autowired(required = false) RagProperties ragProperties) {
        this.roleMapper = roleMapper;
        if (ragProperties == null || ragProperties.getAdminNames() == null) {
            this.adminNames = Set.of();
        } else {
            this.adminNames = ragProperties.getAdminNames().stream()
                    .filter(name -> name != null && !name.isBlank())
                    .map(String::trim)
                    .collect(Collectors.toUnmodifiableSet());
        }
    }

    public void requireAdmin(String userName, Long userId) {
        if (!isAdmin(userName, userId)) {
            throw new ChatForbiddenException(FORBIDDEN_MESSAGE);
        }
    }

    public boolean isAdmin(String userName, Long userId) {
        String trimmed = userName == null ? "" : userName.trim();
        if (trimmed.isEmpty() && userId == null) {
            return false;
        }
        if (!trimmed.isEmpty() && adminNames.contains(trimmed)) {
            return true;
        }
        String roleId = null;
        if (!trimmed.isEmpty()) {
            roleId = roleMapper.selectRoleIdByUserName(trimmed);
        }
        if (roleId == null && userId != null) {
            roleId = roleMapper.selectRoleIdById(userId);
        }
        return isAdminRole(roleId);
    }

    public static boolean isAdminRole(String roleId) {
        if (roleId == null || roleId.isBlank()) {
            return false;
        }
        String normalized = roleId.trim().toUpperCase(Locale.ROOT);
        return normalized.contains("ADMIN") || "0".equals(normalized);
    }
}
