package com.fuzstar.backend.security.rbac.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.rbac.mapper.RbacPermissionMapper;
import com.fuzstar.backend.security.rbac.mapper.RbacRoleMapper;
import com.fuzstar.backend.security.rbac.model.RbacPermission;
import com.fuzstar.backend.security.rbac.model.RbacRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service("rbac")
public class RbacService {

    private final RbacRoleMapper roleMapper;
    private final RbacPermissionMapper permissionMapper;
    private final UserMapper userMapper;
    private final AuditLogService auditLogService;
    private final AuthStateCache authStateCache;

    private final Cache<Long, Set<String>> userPermCache = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofSeconds(30))
            .build();

    public RbacService(RbacRoleMapper roleMapper,
                       RbacPermissionMapper permissionMapper,
                       UserMapper userMapper,
                       AuditLogService auditLogService,
                       AuthStateCache authStateCache) {
        this.roleMapper = roleMapper;
        this.permissionMapper = permissionMapper;
        this.userMapper = userMapper;
        this.auditLogService = auditLogService;
        this.authStateCache = authStateCache;
    }

    public List<RbacPermission> listPermissions() {
        return permissionMapper.selectList(new LambdaQueryWrapper<RbacPermission>()
                .orderByAsc(RbacPermission::getModule)
                .orderByAsc(RbacPermission::getPermKey));
    }

    public List<RoleView> listRoles() {
        List<RbacRole> roles = roleMapper.selectList(new LambdaQueryWrapper<RbacRole>()
                .orderByDesc(RbacRole::getIsSystem)
                .orderByAsc(RbacRole::getRoleKey));
        if (roles == null || roles.isEmpty()) {
            return List.of();
        }
        List<RbacRoleMapper.RolePermRow> batchRows = roleMapper.findAllRolePermissions();
        Map<Long, List<String>> permsByRole = null;
        if (batchRows != null && !batchRows.isEmpty()) {
            permsByRole = new HashMap<>();
            for (RbacRoleMapper.RolePermRow row : batchRows) {
                permsByRole.computeIfAbsent(row.roleId(), k -> new ArrayList<>()).add(row.permKey());
            }
        }
        Map<Long, List<String>> finalPermsByRole = permsByRole;
        return roles.stream()
                .map(r -> new RoleView(r.getId(), r.getRoleKey(), r.getDisplayName(), r.getDescription(),
                        Boolean.TRUE.equals(r.getIsSystem()), Boolean.TRUE.equals(r.getEnabled()),
                        finalPermsByRole != null
                                ? finalPermsByRole.getOrDefault(r.getId(), List.of())
                                : roleMapper.findPermissionKeysByRoleId(r.getId()),
                        r.getCreatedAt(), r.getUpdatedAt()))
                .toList();
    }

    @Transactional
    public RoleView createRole(Long actorId, String rawRoleKey, String displayName, String description, List<String> permKeys) {
        String roleKey = normalizeRoleKey(rawRoleKey);
        if (roleMapper.selectOne(new LambdaQueryWrapper<RbacRole>().eq(RbacRole::getRoleKey, roleKey)) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Role key already exists: " + roleKey);
        }
        Set<String> validPerms = validatePermissionKeys(permKeys);
        OffsetDateTime now = OffsetDateTime.now();
        RbacRole role = new RbacRole();
        role.setRoleKey(roleKey);
        role.setDisplayName(requireNonBlank(displayName, "displayName"));
        role.setDescription(description == null ? "" : description.trim());
        role.setIsSystem(false);
        role.setEnabled(true);
        role.setCreatedAt(now);
        role.setUpdatedAt(now);
        roleMapper.insert(role);

        for (String pk : validPerms) {
            roleMapper.insertRolePermission(role.getId(), pk);
        }
        if (auditLogService != null) {
            auditLogService.record(actorId, "RBAC_ROLE_CREATED", "RBAC_ROLE", role.getId(),
                    Map.of("roleKey", roleKey, "permissions", List.copyOf(validPerms)));
        }
        return toView(role);
    }

    @Transactional
    public RoleView updateRole(Long actorId, Long roleId, String displayName, String description, Boolean enabled) {
        RbacRole role = requireRole(roleId);
        if (Boolean.TRUE.equals(role.getIsSystem()) && Boolean.FALSE.equals(enabled)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Built-in system roles cannot be disabled");
        }
        if (displayName != null && !displayName.isBlank()) {
            role.setDisplayName(displayName.trim());
        }
        if (description != null) {
            role.setDescription(description.trim());
        }
        if (enabled != null) {
            role.setEnabled(enabled);
        }
        role.setUpdatedAt(OffsetDateTime.now());
        roleMapper.updateById(role);
        userPermCache.invalidateAll();
        if (auditLogService != null) {
            auditLogService.record(actorId, "RBAC_ROLE_UPDATED", "RBAC_ROLE", role.getId(),
                    Map.of("roleKey", role.getRoleKey(), "enabled", Boolean.TRUE.equals(role.getEnabled())));
        }
        return toView(role);
    }

    @Transactional
    public RoleView replaceRolePermissions(Long actorId, Long roleId, List<String> permKeys) {
        RbacRole role = requireRole(roleId);
        Set<String> validPerms = validatePermissionKeys(permKeys);
        roleMapper.deleteRolePermissions(role.getId());
        for (String pk : validPerms) {
            roleMapper.insertRolePermission(role.getId(), pk);
        }
        role.setUpdatedAt(OffsetDateTime.now());
        roleMapper.updateById(role);
        userPermCache.invalidateAll();
        if (auditLogService != null) {
            auditLogService.record(actorId, "RBAC_ROLE_PERMISSIONS_UPDATED", "RBAC_ROLE", role.getId(),
                    Map.of("roleKey", role.getRoleKey(), "permissions", List.copyOf(validPerms)));
        }
        return toView(role);
    }

    @Transactional
    public void deleteRole(Long actorId, Long roleId) {
        RbacRole role = requireRole(roleId);
        if (Boolean.TRUE.equals(role.getIsSystem())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Built-in system roles cannot be deleted");
        }
        roleMapper.deleteById(roleId);
        userPermCache.invalidateAll();
        if (auditLogService != null) {
            auditLogService.record(actorId, "RBAC_ROLE_DELETED", "RBAC_ROLE", roleId,
                    Map.of("roleKey", role.getRoleKey()));
        }
    }

    @Transactional
    public UserRbacView assignRoleToUser(Long actorId, Long userId, Long roleId) {
        User user = userMapper.selectById(userId);
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        RbacRole role = requireRole(roleId);
        if (!Boolean.TRUE.equals(role.getEnabled())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Cannot assign a disabled role");
        }
        roleMapper.assignUserRole(userId, roleId, actorId);
        userPermCache.invalidate(userId);
        if (authStateCache != null) {
            authStateCache.evictUser(userId);
        }
        if (auditLogService != null) {
            auditLogService.record(actorId, "RBAC_USER_ROLE_ASSIGNED", "USER", userId,
                    Map.of("roleId", String.valueOf(roleId), "roleKey", role.getRoleKey()));
        }
        return getUserRbac(userId);
    }

    @Transactional
    public UserRbacView revokeRoleFromUser(Long actorId, Long userId, Long roleId) {
        RbacRole role = requireRole(roleId);
        roleMapper.revokeUserRole(userId, roleId);
        userPermCache.invalidate(userId);
        if (authStateCache != null) {
            authStateCache.evictUser(userId);
        }
        if (auditLogService != null) {
            auditLogService.record(actorId, "RBAC_USER_ROLE_REVOKED", "USER", userId,
                    Map.of("roleId", String.valueOf(roleId), "roleKey", role.getRoleKey()));
        }
        return getUserRbac(userId);
    }

    public UserRbacView getUserRbac(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        List<String> roleKeys = roleMapper.findActiveRolesByUserId(userId).stream()
                .map(RbacRole::getRoleKey)
                .toList();
        Set<String> perms = getEffectivePermissions(user);
        return new UserRbacView(userId, user.getRole(), roleKeys, List.copyOf(perms));
    }

    public Set<String> getEffectivePermissions(User user) {
        if (user == null) {
            return Set.of();
        }
        if ("ADMIN".equalsIgnoreCase(user.getRole())) {
            Set<String> all = new LinkedHashSet<>();
            for (RbacPermission p : listPermissions()) {
                all.add(p.getPermKey());
            }
            return all;
        }
        Set<String> perms = new LinkedHashSet<>(roleMapper.findEffectivePermissionsByUserId(user.getId()));
        if (user.getRole() != null && !user.getRole().isBlank()) {
            perms.addAll(roleMapper.findPermissionsByRoleKey(user.getRole().trim().toUpperCase()));
        }
        return perms;
    }

    /**
     * SpEL helper for @PreAuthorize("@rbac.hasPerm('config:write')").
     */
    public boolean hasPerm(String permKey) {
        if (permKey == null || permKey.isBlank()) {
            return false;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal principal)) {
            return false;
        }
        if ("ADMIN".equalsIgnoreCase(principal.role())) {
            return true;
        }
        Set<String> cached = userPermCache.get(principal.userId(), uid -> {
            User user = userMapper.selectById(uid);
            return Set.copyOf(getEffectivePermissions(user));
        });
        return cached != null && cached.contains(permKey.trim().toLowerCase());
    }

    private RbacRole requireRole(Long roleId) {
        RbacRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Role not found");
        }
        return role;
    }

    private Set<String> validatePermissionKeys(List<String> permKeys) {
        if (permKeys == null || permKeys.isEmpty()) {
            return Set.of();
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String raw : permKeys) {
            if (raw != null && !raw.isBlank()) {
                String key = raw.trim().toLowerCase();
                if (permissionMapper.selectById(key) == null) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unknown permission key: " + key);
                }
                cleaned.add(key);
            }
        }
        return cleaned;
    }

    private RoleView toView(RbacRole r) {
        return new RoleView(r.getId(), r.getRoleKey(), r.getDisplayName(), r.getDescription(),
                Boolean.TRUE.equals(r.getIsSystem()), Boolean.TRUE.equals(r.getEnabled()),
                roleMapper.findPermissionKeysByRoleId(r.getId()), r.getCreatedAt(), r.getUpdatedAt());
    }

    private static String normalizeRoleKey(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase();
        if (!s.matches("^[A-Z][A-Z0-9_]{2,63}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "roleKey must match ^[A-Z][A-Z0-9_]{2,63}$");
        }
        return s;
    }

    private static String requireNonBlank(String val, String field) {
        if (val == null || val.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        return val.trim();
    }

    public record RoleView(
            Long id,
            String roleKey,
            String displayName,
            String description,
            boolean isSystem,
            boolean enabled,
            List<String> permissions,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {}

    public record UserRbacView(
            Long userId,
            String baseRole,
            List<String> customRoles,
            List<String> effectivePermissions
    ) {}
}
