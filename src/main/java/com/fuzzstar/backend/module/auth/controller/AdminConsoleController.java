package com.fuzzstar.backend.module.auth.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.access.Permissions;
import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.mapper.RoleMapper;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.auth.service.ClientService;
import com.fuzzstar.backend.module.forum.mapper.ForumSectionMapper;
import com.fuzzstar.backend.module.forum.mapper.ForumTopicMapper;
import com.fuzzstar.backend.module.report.entity.UserMuteEntity;
import com.fuzzstar.backend.module.report.mapper.AppealMapper;
import com.fuzzstar.backend.module.report.mapper.ReportMapper;
import com.fuzzstar.backend.module.report.mapper.UserMuteMapper;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 管理台入口数据：一次性返回当前账号的有效权限点与概览计数。
 * 计数按权限点裁剪，普通用户拿不到任何管理数据。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminConsoleController {

    private final AccessControl accessControl;
    private final ReportMapper reportMapper;
    private final AppealMapper appealMapper;
    private final UserMapper userMapper;
    private final UserMuteMapper userMuteMapper;
    private final RoleMapper roleMapper;
    private final ForumSectionMapper sectionMapper;
    private final ForumTopicMapper topicMapper;
    private final ClientService clientService;

    public AdminConsoleController(AccessControl accessControl, ReportMapper reportMapper,
                                  AppealMapper appealMapper, UserMapper userMapper,
                                  UserMuteMapper userMuteMapper, RoleMapper roleMapper,
                                  ForumSectionMapper sectionMapper, ForumTopicMapper topicMapper,
                                  ClientService clientService) {
        this.accessControl = accessControl;
        this.reportMapper = reportMapper;
        this.appealMapper = appealMapper;
        this.userMapper = userMapper;
        this.userMuteMapper = userMuteMapper;
        this.roleMapper = roleMapper;
        this.sectionMapper = sectionMapper;
        this.topicMapper = topicMapper;
        this.clientService = clientService;
    }

    public record Stats(long pendingReports, long pendingAppeals, long bannedUsers,
                        long activeMutes, long clients, long sections, long topics, long roles) {
    }

    public record ConsoleView(List<String> permissions, Stats stats, String generatedAt) {
    }

    @GetMapping("/console")
    public ApiResult<ConsoleView> console(@AuthenticationPrincipal Jwt jwt) {
        long userId = currentUserId(jwt);
        List<String> permissions = effectivePermissions(userId);
        if (permissions.isEmpty()) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        Set<String> set = new LinkedHashSet<>(permissions);
        Stats stats = new Stats(
                set.contains(Permissions.MODERATION_REPORT_HANDLE) ? countPendingReports() : 0,
                set.contains(Permissions.MODERATION_APPEAL_HANDLE) ? countPendingAppeals() : 0,
                set.contains(Permissions.MODERATION_USER_BAN) ? countBannedUsers() : 0,
                set.contains(Permissions.MODERATION_USER_MUTE) ? countActiveMutes() : 0,
                set.contains(Permissions.CLIENT_MANAGE) ? clientService.list().size() : 0,
                set.contains(Permissions.FORUM_SECTION_MANAGE) ? countSections() : 0,
                set.contains(Permissions.FORUM_SECTION_MANAGE) ? countTopics() : 0,
                set.contains(Permissions.ROLE_ASSIGN) ? countRoles() : 0);
        return ApiResult.ok(new ConsoleView(permissions, stats, LocalDateTime.now().toString()));
    }

    private List<String> effectivePermissions(long userId) {
        if (accessControl.isSuperAdmin(userId)) {
            return Permissions.ALL;
        }
        Set<String> result = new LinkedHashSet<>();
        accessControl.permissionSetsOf(userId).values().forEach(result::addAll);
        return List.copyOf(result);
    }

    private long countPendingReports() {
        Long n = reportMapper.selectCount(new LambdaQueryWrapper<com.fuzzstar.backend.module.report.entity.ReportEntity>()
                .eq(com.fuzzstar.backend.module.report.entity.ReportEntity::getStatus, 0));
        return n == null ? 0 : n;
    }

    private long countPendingAppeals() {
        Long n = appealMapper.selectCount(new LambdaQueryWrapper<com.fuzzstar.backend.module.report.entity.AppealEntity>()
                .eq(com.fuzzstar.backend.module.report.entity.AppealEntity::getStatus, 0));
        return n == null ? 0 : n;
    }

    private long countBannedUsers() {
        Long n = userMapper.selectCount(new LambdaQueryWrapper<com.fuzzstar.backend.module.auth.entity.UserEntity>()
                .eq(com.fuzzstar.backend.module.auth.entity.UserEntity::getStatus, 1));
        return n == null ? 0 : n;
    }

    private long countActiveMutes() {
        Long n = userMuteMapper.selectCount(new LambdaQueryWrapper<UserMuteEntity>()
                .gt(UserMuteEntity::getMutedUntil, LocalDateTime.now()));
        return n == null ? 0 : n;
    }

    private long countSections() {
        Long n = sectionMapper.selectCount(null);
        return n == null ? 0 : n;
    }

    private long countTopics() {
        Long n = topicMapper.selectCount(new LambdaQueryWrapper<com.fuzzstar.backend.module.forum.entity.ForumTopicEntity>()
                .eq(com.fuzzstar.backend.module.forum.entity.ForumTopicEntity::getStatus, 0));
        return n == null ? 0 : n;
    }

    private long countRoles() {
        Long n = roleMapper.selectCount(null);
        return n == null ? 0 : n;
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
