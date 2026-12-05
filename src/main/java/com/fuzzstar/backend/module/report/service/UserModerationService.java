package com.fuzzstar.backend.module.report.service;

import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.service.TokenService;
import com.fuzzstar.backend.module.auth.service.UserStatusCache;
import com.fuzzstar.backend.module.auth.service.UserService;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户封禁/解封的统一入口。除改状态外做三件事保证封禁即时生效：
 * 吊销该用户全部刷新令牌、驱逐状态缓存（访问令牌实时拦截）、系统通知。
 * 举报处置（ModerationService）的用户封禁分支也走这里，逻辑单一出处。
 */
@Service
public class UserModerationService {

    public static final int STATUS_ACTIVE = 0;
    public static final int STATUS_BANNED = 1;

    private final UserService userService;
    private final TokenService tokenService;
    private final UserStatusCache statusCache;
    private final NotificationService notificationService;
    private final AccessControl access;

    public UserModerationService(UserService userService, TokenService tokenService,
                                 UserStatusCache statusCache,
                                 NotificationService notificationService, AccessControl access) {
        this.userService = userService;
        this.tokenService = tokenService;
        this.statusCache = statusCache;
        this.notificationService = notificationService;
        this.access = access;
    }

    public record BanReq(String reason) {
    }

    /** 直接封禁：要求 moderation:user:ban。已封禁账号重复封禁报参数错误。 */
    @Transactional
    public void ban(long operatorId, long targetUserId, String reason) {
        access.require(operatorId, com.fuzzstar.backend.common.access.Permissions.MODERATION_USER_BAN);
        requireOperable(operatorId, targetUserId);
        UserEntity target = requireUser(targetUserId);
        if (target.getStatus() != null && target.getStatus() == STATUS_BANNED) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该账号已是封禁状态");
        }
        userService.updateStatus(targetUserId, STATUS_BANNED);
        afterStatusChange(targetUserId,
                "你的账号已被封禁" + (reason == null || reason.isBlank() ? ""
                        : "，原因：" + reason.strip()) + "，如有异议请提交申诉");
    }

    /** 直接解封：要求 moderation:user:ban（与申诉解封同一效果）。 */
    @Transactional
    public void unban(long operatorId, long targetUserId) {
        access.require(operatorId, com.fuzzstar.backend.common.access.Permissions.MODERATION_USER_BAN);
        requireOperable(operatorId, targetUserId);
        UserEntity target = requireUser(targetUserId);
        if (target.getStatus() == null || target.getStatus() != STATUS_BANNED) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该账号不在封禁状态");
        }
        userService.updateStatus(targetUserId, STATUS_ACTIVE);
        afterStatusChange(targetUserId, "你的账号封禁已解除，欢迎回来");
    }

    /**
     * 供举报处置等内部链路复用：只做状态变更 + 生效三件套，不再校验权限
     * （调用方权限已在举报处理处校验过）。目标已是封禁状态则静默返回。
     */
    @Transactional
    public void banInternal(long targetUserId, String reason) {
        UserEntity target = userService.getById(targetUserId);
        if (target == null || (target.getStatus() != null && target.getStatus() == STATUS_BANNED)) {
            return;
        }
        userService.updateStatus(targetUserId, STATUS_BANNED);
        afterStatusChange(targetUserId,
                "你的账号已被封禁" + (reason == null || reason.isBlank() ? ""
                        : "，原因：" + reason.strip()) + "，如有异议请提交申诉");
    }

    private void afterStatusChange(long targetUserId, String message) {
        // 三件套：吊销全部刷新令牌 + 驱逐状态缓存（访问令牌实时拦截）+ 系统通知
        tokenService.revokeAllForUser(targetUserId);
        statusCache.evict(targetUserId);
        notificationService.create(targetUserId, NotificationService.TYPE_SYSTEM, message, null);
    }

    private void requireOperable(long operatorId, long targetUserId) {
        if (operatorId == targetUserId) {
            throw new BizException(ErrorCode.USER_TARGET_PROTECTED, "不能对自己执行封禁/解封");
        }
        if (access.isSuperAdmin(targetUserId)) {
            throw new BizException(ErrorCode.USER_TARGET_PROTECTED, "超管账号不受封禁操作影响");
        }
    }

    private UserEntity requireUser(long userId) {
        UserEntity user = userService.getById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "目标用户不存在");
        }
        return user;
    }
}
