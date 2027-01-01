package com.fuzstar.backend.security.rbac;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.rbac.mapper.RbacPermissionMapper;
import com.fuzstar.backend.security.rbac.mapper.RbacRoleMapper;
import com.fuzstar.backend.security.rbac.model.RbacPermission;
import com.fuzstar.backend.security.rbac.model.RbacRole;
import com.fuzstar.backend.security.rbac.service.RbacService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RbacServiceTest {

    private RbacRoleMapper roleMapper;
    private RbacPermissionMapper permissionMapper;
    private UserMapper userMapper;
    private AuditLogService auditLogService;
    private RbacService service;

    @BeforeEach
    void setUp() {
        roleMapper = mock(RbacRoleMapper.class);
        permissionMapper = mock(RbacPermissionMapper.class);
        userMapper = mock(UserMapper.class);
        auditLogService = mock(AuditLogService.class);
        service = new RbacService(roleMapper, permissionMapper, userMapper, auditLogService, mock(AuthStateCache.class));
    }

    @Test
    void createRoleShouldValidateKeysAndPersistPermissions() {
        when(roleMapper.selectOne(any())).thenReturn(null);
        RbacPermission perm = new RbacPermission();
        perm.setPermKey("convention:review");
        when(permissionMapper.selectById("convention:review")).thenReturn(perm);
        doAnswer(inv -> {
            RbacRole r = inv.getArgument(0);
            r.setId(101L);
            return 1;
        }).when(roleMapper).insert(any(RbacRole.class));
        when(roleMapper.findPermissionKeysByRoleId(101L)).thenReturn(List.of("convention:review"));

        var created = service.createRole(1L, "convention_ops", "Convention Ops", "Reviews cons", List.of("convention:review"));
        assertThat(created.roleKey()).isEqualTo("CONVENTION_OPS");
        assertThat(created.permissions()).containsExactly("convention:review");
        verify(roleMapper).insertRolePermission(101L, "convention:review");

        assertThatThrownBy(() -> service.createRole(1L, "bad-key", "Bad", "", List.of()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> service.createRole(1L, "OTHER_OPS", "Other", "", List.of("does:not_exist")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void systemRolesCannotBeDeletedOrDisabled() {
        RbacRole sys = new RbacRole();
        sys.setId(1L);
        sys.setRoleKey("ADMIN");
        sys.setIsSystem(true);
        sys.setEnabled(true);
        when(roleMapper.selectById(1L)).thenReturn(sys);

        assertThatThrownBy(() -> service.deleteRole(1L, 1L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        assertThatThrownBy(() -> service.updateRole(1L, 1L, null, null, false))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void assignAndRevokeRoleShouldComputeEffectivePermissions() {
        User u = new User();
        u.setId(50L);
        u.setRole("USER");
        u.setStatus("ACTIVE");
        when(userMapper.selectById(50L)).thenReturn(u);

        RbacRole role = new RbacRole();
        role.setId(101L);
        role.setRoleKey("CONVENTION_OPS");
        role.setIsSystem(false);
        role.setEnabled(true);
        when(roleMapper.selectById(101L)).thenReturn(role);
        when(roleMapper.findActiveRolesByUserId(50L)).thenReturn(List.of(role));
        when(roleMapper.findEffectivePermissionsByUserId(50L)).thenReturn(List.of("convention:review"));
        when(roleMapper.findPermissionsByRoleKey("USER")).thenReturn(List.of());

        var assigned = service.assignRoleToUser(1L, 50L, 101L);
        assertThat(assigned.customRoles()).containsExactly("CONVENTION_OPS");
        assertThat(assigned.effectivePermissions()).containsExactly("convention:review");
        verify(roleMapper).assignUserRole(50L, 101L, 1L);

        service.revokeRoleFromUser(1L, 50L, 101L);
        verify(roleMapper).revokeUserRole(50L, 101L);
    }

    @Test
    void hasPermShouldRespectAdminShortcutAndCustomRolePermissions() {
        var adminPrincipal = new com.fuzstar.backend.security.auth.AuthPrincipal(1L, "admin", "ADMIN", 1, null);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(adminPrincipal, null, List.of()));
        try {
            assertThat(service.hasPerm("config:write")).isTrue();
            assertThat(service.hasPerm(" ")).isFalse();

            var userPrincipal = new com.fuzstar.backend.security.auth.AuthPrincipal(50L, "member", "USER", 1, null);
            org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                    new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(userPrincipal, null, List.of()));
            User u = new User();
            u.setId(50L);
            u.setRole("USER");
            u.setStatus("ACTIVE");
            when(userMapper.selectById(50L)).thenReturn(u);
            when(roleMapper.findEffectivePermissionsByUserId(50L)).thenReturn(List.of("convention:review"));
            when(roleMapper.findPermissionsByRoleKey("USER")).thenReturn(List.of());

            assertThat(service.hasPerm("convention:review")).isTrue();
            assertThat(service.hasPerm("config:write")).isFalse();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void assignDisabledRoleAndReplacePermissionsShouldValidateProperly() {
        User u = new User();
        u.setId(50L);
        u.setRole("USER");
        u.setStatus("ACTIVE");
        when(userMapper.selectById(50L)).thenReturn(u);

        RbacRole disabled = new RbacRole();
        disabled.setId(102L);
        disabled.setRoleKey("DISABLED_OPS");
        disabled.setIsSystem(false);
        disabled.setEnabled(false);
        when(roleMapper.selectById(102L)).thenReturn(disabled);

        assertThatThrownBy(() -> service.assignRoleToUser(1L, 50L, 102L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        RbacPermission perm = new RbacPermission();
        perm.setPermKey("audit:read");
        when(permissionMapper.selectById("audit:read")).thenReturn(perm);
        when(roleMapper.findPermissionKeysByRoleId(102L)).thenReturn(List.of("audit:read"));

        var replaced = service.replaceRolePermissions(1L, 102L, List.of("audit:read"));
        assertThat(replaced.permissions()).containsExactly("audit:read");
        verify(roleMapper).deleteRolePermissions(102L);
        verify(roleMapper).insertRolePermission(102L, "audit:read");
    }
}
