package com.fuzzstar.backend.module.report.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.access.Permissions;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ModerationProperties;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.service.UserService;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import com.fuzzstar.backend.module.report.entity.UserMuteEntity;
import com.fuzzstar.backend.module.report.mapper.UserMuteMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 禁言体系。两级作用域：全站禁言（动态/评论/全部版区都不能发内容）
 * 与版区禁言（仅该版区），到期自动失效。
 * 权限规则：全局授权 moderation:user:mute 可全站禁言；
 * 版区授权（或全局授权）可在对应版区禁言。
 */
@Service
public class MuteService {

    public static final int SCOPE_GLOBAL = 0;
    public static final int SCOPE_SECTION = 1;

    private static final int MAX_HOURS = 24 * 30;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final UserMuteMapper muteMapper;
    private final UserService userService;
    private final NotificationService notificationService;
    private final AccessControl access;
    private final ModerationProperties moderationProps;

    public MuteService(UserMuteMapper muteMapper, UserService userService,
                       NotificationService notificationService, AccessControl access,
                       ModerationProperties moderationProps) {
        this.muteMapper = muteMapper;
        this.userService = userService;
        this.notificationService = notificationService;
        this.access = access;
        this.moderationProps = moderationProps;
    }

    public record MuteView(long id, int scopeType, long scopeId, String reason,
                           long operatorId, String mutedUntil, String createdAt) {
    }

    public record MuteCmd(Integer scopeType, Long scopeId, Integer hours, String reason) {
    }

    public record UnmuteCmd(Integer scopeType, Long scopeId) {
    }

    /**
     * 内容发布前的禁言检查。sectionId<=0 表示无版区语境（动态/评论），
     * 只受全站禁言约束；否则全站或该版区禁言任一命中即拒绝。
     */
    public void requireNotMuted(long userId, long sectionId) {
        LocalDateTime now = LocalDateTime.now();
        UserMuteEntity hit = muteMapper.selectOne(new LambdaQueryWrapper<UserMuteEntity>()
                .eq(UserMuteEntity::getUserId, userId)
                .gt(UserMuteEntity::getMutedUntil, now)
                .and(w -> w.eq(UserMuteEntity::getScopeType, SCOPE_GLOBAL)
                        .or(sectionId > 0, o -> o.eq(UserMuteEntity::getScopeType, SCOPE_SECTION)
                                .eq(UserMuteEntity::getScopeId, sectionId)))
                .last("LIMIT 1"));
        if (hit != null) {
            String scope = hit.getScopeType() == SCOPE_GLOBAL
                    ? "全站" : "版区 " + hit.getScopeId();
            throw new BizException(ErrorCode.USER_MUTED,
                    "你已被" + scope + "禁言至 " + hit.getMutedUntil().format(FMT)
                            + (hit.getReason() == null || hit.getReason().isBlank()
                            ? "" : "（" + hit.getReason() + "）"));
        }
    }

    /** 给用户施加禁言。按作用域校验操作者权限，操作者不能禁言自己或超管。 */
    public MuteView mute(long operatorId, long targetUserId, MuteCmd cmd) {
        int scopeType = cmd.scopeType() == null ? SCOPE_GLOBAL : cmd.scopeType();
        long scopeId = cmd.scopeId() == null ? 0 : cmd.scopeId();
        if (scopeType != SCOPE_GLOBAL && scopeType != SCOPE_SECTION) {
            throw new BizException(ErrorCode.PARAM_INVALID, "scopeType 取值 0（全站）/1（版区）");
        }
        if (scopeType == SCOPE_GLOBAL) {
            if (scopeId != 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "全站禁言 scopeId 必须为 0");
            }
            access.require(operatorId, Permissions.MODERATION_USER_MUTE);
        } else {
            if (scopeId <= 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "版区禁言必须指定 scopeId");
            }
            access.requireForSection(operatorId, Permissions.MODERATION_USER_MUTE, scopeId);
        }
        if (cmd.hours() == null || cmd.hours() < 1 || cmd.hours() > MAX_HOURS) {
            throw new BizException(ErrorCode.PARAM_INVALID, "禁言时长 hours 取值 1-" + MAX_HOURS);
        }
        if (operatorId == targetUserId) {
            throw new BizException(ErrorCode.USER_TARGET_PROTECTED, "不能禁言自己");
        }
        UserEntity target = userService.getById(targetUserId);
        if (target == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "目标用户不存在");
        }
        if (moderationProps.isAdmin(target.getId())) {
            throw new BizException(ErrorCode.USER_TARGET_PROTECTED, "超管账号不受禁言约束");
        }
        if (target.getStatus() != null && target.getStatus() == 1) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该账号已封禁，无需禁言");
        }
        String trimmedReason = cmd.reason() == null ? "" : cmd.reason().strip();
        if (trimmedReason.length() > 200) {
            throw new BizException(ErrorCode.PARAM_INVALID, "禁言原因最长 200 字");
        }
        // 同作用域重复禁言直接覆盖，避免残留记录累积
        muteMapper.delete(new LambdaQueryWrapper<UserMuteEntity>()
                .eq(UserMuteEntity::getUserId, targetUserId)
                .eq(UserMuteEntity::getScopeType, scopeType)
                .eq(UserMuteEntity::getScopeId, scopeId));

        UserMuteEntity row = new UserMuteEntity();
        row.setUserId(targetUserId);
        row.setScopeType(scopeType);
        row.setScopeId(scopeId);
        row.setReason(trimmedReason);
        row.setOperatorId(operatorId);
        row.setMutedUntil(LocalDateTime.now().plusHours(cmd.hours()));
        muteMapper.insert(row);

        String scopeText = scopeType == SCOPE_GLOBAL ? "全站" : "版区 " + scopeId;
        notificationService.create(targetUserId, NotificationService.TYPE_SYSTEM,
                "你已被" + scopeText + "禁言至 " + row.getMutedUntil().format(FMT)
                        + (trimmedReason.isBlank() ? "" : "，原因：" + trimmedReason), null);
        return toView(row);
    }

    /** 解除禁言（该作用域下生效与过期记录一并清除） */
    public void unmute(long operatorId, long targetUserId, UnmuteCmd cmd) {
        int scopeType = cmd.scopeType() == null ? SCOPE_GLOBAL : cmd.scopeType();
        long scopeId = cmd.scopeId() == null ? 0 : cmd.scopeId();
        if (scopeType != SCOPE_GLOBAL && scopeType != SCOPE_SECTION) {
            throw new BizException(ErrorCode.PARAM_INVALID, "scopeType 取值 0（全站）/1（版区）");
        }
        if (scopeType == SCOPE_GLOBAL) {
            access.require(operatorId, Permissions.MODERATION_USER_MUTE);
        } else {
            if (scopeId <= 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "版区禁言必须指定 scopeId");
            }
            access.requireForSection(operatorId, Permissions.MODERATION_USER_MUTE, scopeId);
        }
        if (userService.getById(targetUserId) == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "目标用户不存在");
        }
        int deleted = muteMapper.delete(new LambdaQueryWrapper<UserMuteEntity>()
                .eq(UserMuteEntity::getUserId, targetUserId)
                .eq(UserMuteEntity::getScopeType, scopeType)
                .eq(UserMuteEntity::getScopeId, scopeId));
        if (deleted > 0) {
            notificationService.create(targetUserId, NotificationService.TYPE_SYSTEM,
                    (scopeType == SCOPE_GLOBAL ? "全站" : "版区 " + scopeId) + "禁言已解除", null);
        }
    }

    /** 用户当前全部生效中的禁言 */
    public List<MuteView> activeMutes(long userId) {
        return muteMapper.selectList(Wrappers.<UserMuteEntity>lambdaQuery()
                        .eq(UserMuteEntity::getUserId, userId)
                        .gt(UserMuteEntity::getMutedUntil, LocalDateTime.now()))
                .stream().map(this::toView).toList();
    }

    private MuteView toView(UserMuteEntity row) {
        return new MuteView(row.getId(), row.getScopeType(), row.getScopeId(), row.getReason(),
                row.getOperatorId(), row.getMutedUntil().format(FMT),
                row.getCreatedAt() == null ? null : row.getCreatedAt().format(FMT));
    }
}
