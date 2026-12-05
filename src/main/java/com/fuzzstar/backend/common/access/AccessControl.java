package com.fuzzstar.backend.common.access;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ModerationProperties;
import com.fuzzstar.backend.module.auth.entity.RoleEntity;
import com.fuzzstar.backend.module.auth.entity.UserRoleEntity;
import com.fuzzstar.backend.module.auth.mapper.RoleMapper;
import com.fuzzstar.backend.module.auth.mapper.UserRoleMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 权限判定唯一入口。模型：带作用域的 RBAC + 资源属性层。
 *
 * <ul>
 *   <li>超管兜底：ADMIN_USER_IDS 白名单恒为 true，保证角色体系故障时仍有管理通路</li>
 *   <li>全局权限：scope 0=0；可作用域权限：全局授权或该作用域授权任一命中</li>
 *   <li>所有权与资源状态判定不在本类——那是资源属性，由各 service 按原逻辑处理</li>
 * </ul>
 */
@Component
public class AccessControl {

    /** scope_type：全局 */
    public static final int SCOPE_GLOBAL = 0;
    /** scope_type：版区 */
    public static final int SCOPE_SECTION = 1;

    private final UserRoleMapper userRoleMapper;
    private final RoleMapper roleMapper;
    private final ModerationProperties moderationProps;

    public AccessControl(UserRoleMapper userRoleMapper, RoleMapper roleMapper,
                         ModerationProperties moderationProps) {
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.moderationProps = moderationProps;
    }

    /** 超管：环境变量白名单，独立于角色表，兜底通路 */
    public boolean isSuperAdmin(long userId) {
        return moderationProps.isAdmin(userId);
    }

    /** 是否持有指定全局权限点 */
    public boolean has(long userId, String permission) {
        return has(userId, permission, SCOPE_GLOBAL, 0);
    }

    /**
     * 是否持有指定权限。可作用域权限在全局授权或精确作用域授权任一命中即 true；
     * 全局作用域的授权覆盖一切具体作用域。
     */
    public boolean has(long userId, String permission, int scopeType, long scopeId) {
        if (isSuperAdmin(userId)) {
            return true;
        }
        List<UserRoleEntity> grants = userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRoleEntity>()
                        .eq(UserRoleEntity::getUserId, userId));
        if (grants.isEmpty()) {
            return false;
        }
        Map<String, RoleEntity> roles = loadRoles(grants);
        for (UserRoleEntity grant : grants) {
            if (!permits(roles.get(grant.getRoleCode()), permission)) {
                continue;
            }
            if (grant.getScopeType() == scopeType && grant.getScopeId() == scopeId) {
                return true;
            }
            if (grant.getScopeType() == SCOPE_GLOBAL && scopeType != SCOPE_GLOBAL) {
                return true;
            }
        }
        return false;
    }

    /** 版区权限判定：全局授权或该版区授权 */
    public boolean hasForSection(long userId, String permission, long sectionId) {
        return has(userId, permission, SCOPE_SECTION, sectionId);
    }

    /** 校验全局权限点，不满足抛 403 */
    public void require(long userId, String permission) {
        if (!has(userId, permission)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    /** 校验可作用域权限点（全局或指定版区任一命中），不满足抛 403 */
    public void requireForSection(long userId, String permission, long sectionId) {
        if (!hasForSection(userId, permission, sectionId)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    /** 用户持有的全部角色（含作用域），用于 JWT claims 与个人页展示 */
    public List<String> rolesOf(long userId) {
        List<UserRoleEntity> grants = userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRoleEntity>()
                        .eq(UserRoleEntity::getUserId, userId));
        List<String> roles = new ArrayList<>();
        for (UserRoleEntity grant : grants) {
            roles.add(grant.getScopeType() == SCOPE_GLOBAL
                    ? grant.getRoleCode()
                    : grant.getRoleCode() + "@" + grant.getScopeType() + ":" + grant.getScopeId());
        }
        return roles;
    }

    /**
     * 一次性载入用户全部授权对应的角色权限集，避免逐判定点查库。
     * 返回 roleCode -> 权限点集合。
     */
    public Map<String, List<String>> permissionSetsOf(long userId) {
        List<UserRoleEntity> grants = userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRoleEntity>()
                        .eq(UserRoleEntity::getUserId, userId));
        Map<String, List<String>> sets = new HashMap<>();
        Map<String, RoleEntity> roles = loadRoles(grants);
        for (UserRoleEntity grant : grants) {
            RoleEntity role = roles.get(grant.getRoleCode());
            if (role != null && !sets.containsKey(grant.getRoleCode())) {
                sets.put(grant.getRoleCode(), Arrays.asList(role.getPermissions().split(",")));
            }
        }
        return sets;
    }

    private Map<String, RoleEntity> loadRoles(List<UserRoleEntity> grants) {
        Map<String, RoleEntity> roles = new HashMap<>();
        if (grants.isEmpty()) {
            return roles;
        }
        List<String> codes = grants.stream()
                .map(UserRoleEntity::getRoleCode).distinct().toList();
        for (RoleEntity role : roleMapper.selectList(
                new LambdaQueryWrapper<RoleEntity>().in(RoleEntity::getCode, codes))) {
            roles.put(role.getCode(), role);
        }
        return roles;
    }

    private boolean permits(RoleEntity role, String permission) {
        return role != null && Arrays.asList(role.getPermissions().split(",")).contains(permission);
    }
}
