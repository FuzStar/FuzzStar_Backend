package com.fuzzstar.backend.module.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.entity.RoleEntity;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.entity.UserRoleEntity;
import com.fuzzstar.backend.module.auth.mapper.RoleMapper;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.auth.mapper.UserRoleMapper;
import com.fuzzstar.backend.module.forum.entity.ForumSectionEntity;
import com.fuzzstar.backend.module.forum.mapper.ForumSectionMapper;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 角色授权。授权以“角色 + 作用域”为单位：全局角色 scope=0/0，
 * 版区角色必须精确到版区 id。撤销与授予都只允许持有 role:assign 的操作者执行。
 */
@Service
public class RoleService {

    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final UserMapper userMapper;
    private final ForumSectionMapper sectionMapper;
    private final NotificationService notificationService;

    public RoleService(RoleMapper roleMapper, UserRoleMapper userRoleMapper,
                       UserMapper userMapper, ForumSectionMapper sectionMapper,
                       NotificationService notificationService) {
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.userMapper = userMapper;
        this.sectionMapper = sectionMapper;
        this.notificationService = notificationService;
    }

    public record Grant(long userId, String roleCode, Integer scopeType, Long scopeId) {
    }

    public record RoleView(long id, String code, String name, List<String> permissions, boolean builtin) {
    }

    public record GrantView(long id, String roleCode, String roleName,
                            int scopeType, long scopeId, String grantedAt) {
    }

    public List<RoleView> listRoles() {
        return roleMapper.selectList(new LambdaQueryWrapper<RoleEntity>()
                        .orderByAsc(RoleEntity::getId)).stream()
                .map(r -> new RoleView(r.getId(), r.getCode(), r.getName(),
                        List.of(r.getPermissions().split(",")),
                        r.getBuiltin() != null && r.getBuiltin() == 1))
                .toList();
    }

    public List<GrantView> grantsOf(long userId) {
        Map<String, String> names = roleNames();
        return userRoleMapper.selectList(new LambdaQueryWrapper<UserRoleEntity>()
                        .eq(UserRoleEntity::getUserId, userId)
                        .orderByAsc(UserRoleEntity::getId)).stream()
                .map(g -> new GrantView(g.getId(), g.getRoleCode(),
                        names.getOrDefault(g.getRoleCode(), g.getRoleCode()),
                        g.getScopeType(), g.getScopeId(),
                        g.getCreatedAt() == null ? null : g.getCreatedAt().toString()))
                .toList();
    }

    @Transactional
    public GrantView assign(long operatorId, Grant cmd) {
        if (cmd.scopeType() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少授权作用域");
        }
        RoleEntity role = roleMapper.selectOne(new LambdaQueryWrapper<RoleEntity>()
                .eq(RoleEntity::getCode, cmd.roleCode()));
        if (role == null) {
            throw new BizException(ErrorCode.ROLE_NOT_FOUND);
        }
        if (cmd.scopeType() != AccessControl.SCOPE_GLOBAL && cmd.scopeType() != AccessControl.SCOPE_SECTION) {
            throw new BizException(ErrorCode.ROLE_SCOPE_INVALID);
        }
        // 仅含可作用域权限点的角色（如版主的置顶/锁定/内容管理）必须授予到具体版区，
        // 否则版主权力外溢到全站，作用域设计形同虚设；
        // 混合角色（同时含全局权限点，如 admin）按全局角色授予
        if (allScopeable(role) && cmd.scopeType() != AccessControl.SCOPE_SECTION) {
            throw new BizException(ErrorCode.ROLE_SCOPE_INVALID, "该角色必须授予到具体版区");
        }
        long scopeId = cmd.scopeId() == null ? 0 : cmd.scopeId();
        // 版区角色必须落到具体版区，且版区必须存在；全局角色不允许携带作用域 id
        if (cmd.scopeType() == AccessControl.SCOPE_SECTION) {
            if (scopeId <= 0 || sectionMapper.selectById(scopeId) == null) {
                throw new BizException(ErrorCode.ROLE_SCOPE_INVALID, "版区不存在");
            }
        } else if (scopeId != 0) {
            throw new BizException(ErrorCode.ROLE_SCOPE_INVALID, "全局角色不携带作用域 id");
        }
        UserEntity target = userMapper.selectById(cmd.userId());
        if (target == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "目标用户不存在");
        }

        UserRoleEntity grant = new UserRoleEntity();
        grant.setUserId(cmd.userId());
        grant.setRoleCode(role.getCode());
        grant.setScopeType(cmd.scopeType());
        grant.setScopeId(scopeId);
        grant.setGrantedBy(operatorId);
        try {
            userRoleMapper.insert(grant);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 重复授予按幂等处理，返回既有授权
            UserRoleEntity existing = userRoleMapper.selectOne(new LambdaQueryWrapper<UserRoleEntity>()
                    .eq(UserRoleEntity::getUserId, cmd.userId())
                    .eq(UserRoleEntity::getRoleCode, role.getCode())
                    .eq(UserRoleEntity::getScopeType, cmd.scopeType())
                    .eq(UserRoleEntity::getScopeId, scopeId));
            return toView(existing, roleNames());
        }
        notificationService.create(cmd.userId(), NotificationService.TYPE_SYSTEM,
                scopeNotice(role.getName(), scopeId), null);
        return toView(grant, roleNames());
    }

    @Transactional
    public void revoke(long operatorId, long userId, String roleCode, Integer scopeType, Long scopeId) {
        if (scopeType == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少授权作用域");
        }
        long scopeId0 = scopeId == null ? 0 : scopeId;
        int removed = userRoleMapper.delete(new LambdaQueryWrapper<UserRoleEntity>()
                .eq(UserRoleEntity::getUserId, userId)
                .eq(UserRoleEntity::getRoleCode, roleCode)
                .eq(UserRoleEntity::getScopeType, scopeType)
                .eq(UserRoleEntity::getScopeId, scopeId0));
        if (removed == 0) {
            throw new BizException(ErrorCode.ROLE_NOT_FOUND, "该用户未持有此角色授权");
        }
    }

    /** 角色权限集中是否含可作用域权限点（版区级管理能力） */
    /** 可授予版区作用域的权限点；角色权限点若全部属于该集合，则必须授予到具体版区 */
    private static final Set<String> SCOPEABLE_POINTS = Set.of(
            "forum:topic:pin", "forum:topic:lock",
            "moderation:content:delete", "moderation:content:manage");

    private boolean allScopeable(RoleEntity role) {
        List<String> points = List.of(role.getPermissions().split(","));
        return !points.isEmpty() && points.stream().allMatch(SCOPEABLE_POINTS::contains);
    }

    private Map<String, String> roleNames() {
        Map<String, String> names = new HashMap<>();
        for (RoleEntity r : roleMapper.selectList(null)) {
            names.put(r.getCode(), r.getName());
        }
        return names;
    }

    private GrantView toView(UserRoleEntity grant, Map<String, String> names) {
        return new GrantView(grant.getId(), grant.getRoleCode(),
                names.getOrDefault(grant.getRoleCode(), grant.getRoleCode()),
                grant.getScopeType(), grant.getScopeId(),
                grant.getCreatedAt() == null ? null : grant.getCreatedAt().toString());
    }

    private String scopeNotice(String roleName, long scopeId) {
        if (scopeId == 0) {
            return "你已被授予" + roleName + "角色";
        }
        ForumSectionEntity section = sectionMapper.selectById(scopeId);
        return "你已被授予「" + (section == null ? roleName : section.getName())
                + "」的" + roleName + "角色";
    }
}
