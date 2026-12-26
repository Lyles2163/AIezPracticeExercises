package org.leon.aimodule.chat.provider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.aimodule.chat.exception.ChatForbiddenException;
import org.leon.aimodule.rag.config.RagProperties;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiAdminGuardTest {

    private AiUserRoleMapper roleMapper;
    private RagProperties ragProperties;
    private AiAdminGuard guard;

    @BeforeEach
    void setUp() {
        roleMapper = mock(AiUserRoleMapper.class);
        ragProperties = new RagProperties();
        ragProperties.setAdminNames(List.of("ops_root"));
        guard = new AiAdminGuard(roleMapper, ragProperties);
    }

    @Test
    @DisplayName("角色 0 或包含 ADMIN 放行，普通用户拒绝")
    void roleIdRulesMatchSystemConvention() {
        assertTrue(AiAdminGuard.isAdminRole("0"));
        assertTrue(AiAdminGuard.isAdminRole("ADMIN"));
        assertTrue(AiAdminGuard.isAdminRole("ROLE_ADMIN"));
        assertTrue(AiAdminGuard.isAdminRole(" super_admin "));
        assertFalse(AiAdminGuard.isAdminRole("1"));
        assertFalse(AiAdminGuard.isAdminRole("USER"));
        assertFalse(AiAdminGuard.isAdminRole(null));
        assertFalse(AiAdminGuard.isAdminRole("  "));
    }

    @Test
    @DisplayName("数据库 RoleId=0 的管理员用户允许配置公共 AI")
    void allowsDbAdminByUserName() {
        when(roleMapper.selectRoleIdByUserName("admin")).thenReturn("0");
        assertDoesNotThrow(() -> guard.requireAdmin("admin", 1L));
    }

    @Test
    @DisplayName("按用户名未命中时回退按 userId 查角色")
    void fallsBackToUserIdLookup() {
        when(roleMapper.selectRoleIdByUserName("renamed")).thenReturn(null);
        when(roleMapper.selectRoleIdById(99L)).thenReturn("ADMIN");
        assertDoesNotThrow(() -> guard.requireAdmin("renamed", 99L));
        verify(roleMapper).selectRoleIdById(99L);
    }

    @Test
    @DisplayName("rag.admin-names 白名单内的账号也放行")
    void allowsConfiguredAdminName() {
        assertDoesNotThrow(() -> guard.requireAdmin("ops_root", 2L));
    }

    @Test
    @DisplayName("普通用户与空身份一律抛出 403 异常")
    void rejectsNonAdminAndBlankIdentity() {
        when(roleMapper.selectRoleIdByUserName("alice")).thenReturn("1");
        ChatForbiddenException ex = assertThrows(ChatForbiddenException.class,
                () -> guard.requireAdmin("alice", 10L));
        assertEquals(AiAdminGuard.FORBIDDEN_MESSAGE, ex.getMessage());

        assertThrows(ChatForbiddenException.class, () -> guard.requireAdmin("  ", null));
    }
}
