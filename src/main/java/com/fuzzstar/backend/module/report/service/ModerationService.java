package com.fuzzstar.backend.module.report.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ModerationProperties;
import com.fuzzstar.backend.common.ratelimit.MemoryRateLimiter;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.feed.entity.PostEntity;
import com.fuzzstar.backend.module.feed.mapper.PostMapper;
import com.fuzzstar.backend.module.feed.mapper.PostMediaMapper;
import com.fuzzstar.backend.module.feed.entity.PostMediaEntity;
import com.fuzzstar.backend.module.interact.entity.CommentEntity;
import com.fuzzstar.backend.module.interact.mapper.CommentMapper;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import com.fuzzstar.backend.module.forum.service.ForumService;
import com.fuzzstar.backend.module.report.entity.AppealEntity;
import com.fuzzstar.backend.module.report.entity.ReportEntity;
import com.fuzzstar.backend.module.report.mapper.AppealMapper;
import com.fuzzstar.backend.module.report.mapper.ReportMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 举报与申诉处理。举报目标当前有效才能提交；处理选中"成立"时按目标类型执行对应处置。
 */
@Service
public class ModerationService {

    public static final int TARGET_POST = 1;
    public static final int TARGET_COMMENT = 2;
    public static final int TARGET_USER = 3;
    public static final int TARGET_TOPIC = 4;
    public static final int TARGET_TOPIC_REPLY = 5;
    public static final int RESULT_ACTION = 1;
    public static final int RESULT_REJECT = 2;

    private final ReportMapper reportMapper;
    private final AppealMapper appealMapper;
    private final PostMapper postMapper;
    private final PostMediaMapper postMediaMapper;
    private final CommentMapper commentMapper;
    private final UserMapper userMapper;
    private final ForumService forumService;
    private final NotificationService notificationService;
    private final ModerationProperties props;
    private final MemoryRateLimiter rateLimiter;
    private final UserModerationService userModerationService;
    private final com.fuzzstar.backend.module.auth.service.UserStatusCache statusCache;

    public ModerationService(ReportMapper reportMapper, AppealMapper appealMapper,
                             PostMapper postMapper, PostMediaMapper postMediaMapper,
                             CommentMapper commentMapper, UserMapper userMapper,
                             ForumService forumService, NotificationService notificationService,
                             ModerationProperties props, MemoryRateLimiter rateLimiter,
                             UserModerationService userModerationService,
                             com.fuzzstar.backend.module.auth.service.UserStatusCache statusCache) {
        this.reportMapper = reportMapper;
        this.appealMapper = appealMapper;
        this.postMapper = postMapper;
        this.postMediaMapper = postMediaMapper;
        this.commentMapper = commentMapper;
        this.userMapper = userMapper;
        this.forumService = forumService;
        this.notificationService = notificationService;
        this.props = props;
        this.rateLimiter = rateLimiter;
        this.userModerationService = userModerationService;
        this.statusCache = statusCache;
    }

    public record ReportView(long id, long reporterId, int targetType, long targetId,
                             String reason, String description, int status,
                             String handleNote, String handledAt, String createdAt) {
    }

    public record AppealView(long id, long userId, String description, int status,
                             String handleNote, String handledAt, String createdAt) {
    }

    public record ReportCmd(int targetType, long targetId, String reason, String description) {
    }

    public void report(long reporterId, ReportCmd cmd) {
        if (cmd.targetType() < TARGET_POST || cmd.targetType() > TARGET_TOPIC_REPLY) {
            throw new BizException(ErrorCode.PARAM_INVALID, "举报目标类型取值 1/2/3/4/5");
        }
        validateTargetExists(cmd.targetType(), cmd.targetId());
        String reason = cmd.reason() == null ? "" : cmd.reason().strip();
        if (reason.isEmpty() || reason.length() > 32) {
            throw new BizException(ErrorCode.PARAM_INVALID, "举报理由必填且不超过 32 字");
        }
        String description = cmd.description() == null ? "" : cmd.description().strip();
        if (description.length() > props.maxDescription()) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "补充说明最长 " + props.maxDescription() + " 字");
        }
        if (!rateLimiter.tryAcquire("report:" + reporterId, Duration.ofHours(1), props.reportLimit())) {
            throw new BizException(ErrorCode.COMMENT_LIMIT);
        }
        Long dup = reportMapper.selectCount(new LambdaQueryWrapper<ReportEntity>()
                .eq(ReportEntity::getReporterId, reporterId)
                .eq(ReportEntity::getTargetType, cmd.targetType())
                .eq(ReportEntity::getTargetId, cmd.targetId())
                .eq(ReportEntity::getStatus, 0));
        if (dup > 0) {
            throw new BizException(ErrorCode.REPORT_DUP);
        }

        ReportEntity report = new ReportEntity();
        report.setReporterId(reporterId);
        report.setTargetType(cmd.targetType());
        report.setTargetId(cmd.targetId());
        report.setReason(reason);
        report.setDescription(description.isEmpty() ? null : description);
        report.setStatus(0);
        report.setCreatedAt(LocalDateTime.now());
        reportMapper.insert(report);
    }

    public List<ReportView> listReports(Integer status, long cursor, int limit) {
        List<ReportEntity> rows = reportMapper.selectList(new LambdaQueryWrapper<ReportEntity>()
                .eq(status != null, ReportEntity::getStatus, status)
                .lt(cursor > 0, ReportEntity::getId, cursor)
                .orderByDesc(ReportEntity::getId)
                .last("LIMIT " + limit));
        return rows.stream().map(this::toReportView).toList();
    }

    @Transactional
    public void handleReport(long adminId, long reportId, int result, String note) {
        if (result != RESULT_ACTION && result != RESULT_REJECT) {
            throw new BizException(ErrorCode.PARAM_INVALID, "处理结果取值 1 成立 / 2 驳回");
        }
        ReportEntity report = reportMapper.selectById(reportId);
        if (report == null || report.getStatus() != 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "举报不存在或已处理");
        }
        report.setStatus(result);
        report.setHandlerId(adminId);
        report.setHandleNote(StringUtils.hasText(note) ? note.strip() : null);
        report.setHandledAt(LocalDateTime.now());
        reportMapper.updateById(report);

        if (result == RESULT_ACTION) {
            applyRemoval(report);
        }
        notificationService.create(report.getReporterId(),
                NotificationService.TYPE_REPORT_RESULT,
                result == RESULT_ACTION ? "你的举报已处理，感谢反馈" : "你的举报经核实未成立",
                null);
    }

    @Transactional
    public void submitAppeal(long userId, String description) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(ErrorCode.APPEAL_NOT_ALLOWED);
        }
        Long pending = appealMapper.selectCount(new LambdaQueryWrapper<AppealEntity>()
                .eq(AppealEntity::getUserId, userId)
                .eq(AppealEntity::getStatus, 0));
        if (pending > 0) {
            throw new BizException(ErrorCode.APPEAL_LIMIT);
        }
        AppealEntity appeal = new AppealEntity();
        appeal.setUserId(userId);
        appeal.setDescription(description.strip());
        appeal.setStatus(0);
        appeal.setCreatedAt(LocalDateTime.now());
        appealMapper.insert(appeal);
    }

    public List<AppealView> listAppeals(Integer status, long cursor, int limit) {
        List<AppealEntity> rows = appealMapper.selectList(new LambdaQueryWrapper<AppealEntity>()
                .eq(status != null, AppealEntity::getStatus, status)
                .lt(cursor > 0, AppealEntity::getId, cursor)
                .orderByDesc(AppealEntity::getId)
                .last("LIMIT " + limit));
        return rows.stream().map(this::toAppealView).toList();
    }

    @Transactional
    public void handleAppeal(long adminId, long appealId, int result, String note) {
        if (result != RESULT_ACTION && result != RESULT_REJECT) {
            throw new BizException(ErrorCode.PARAM_INVALID, "处理结果取值 1 通过 / 2 驳回");
        }
        AppealEntity appeal = appealMapper.selectById(appealId);
        if (appeal == null || appeal.getStatus() != 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "申诉不存在或已处理");
        }
        appeal.setStatus(result);
        appeal.setHandleNote(StringUtils.hasText(note) ? note.strip() : null);
        appeal.setHandledAt(LocalDateTime.now());
        appealMapper.updateById(appeal);

        if (result == RESULT_ACTION) {
            UserEntity user = userMapper.selectById(appeal.getUserId());
            if (user != null) {
                user.setStatus(0);
                userMapper.updateById(user);
            }
            // 申诉解封同样要即时生效：驱逐状态缓存，访问令牌放行
            statusCache.evict(appeal.getUserId());
            notificationService.create(appeal.getUserId(), NotificationService.TYPE_SYSTEM,
                    "你的申诉已通过，封禁已解除", null);
        }
    }

    private void validateTargetExists(int targetType, long targetId) {
        boolean exists = switch (targetType) {
            case TARGET_POST -> {
                PostEntity post = postMapper.selectById(targetId);
                yield post != null && post.getStatus() == 0;
            }
            case TARGET_COMMENT -> {
                CommentEntity comment = commentMapper.selectById(targetId);
                yield comment != null && comment.getStatus() == 0;
            }
            case TARGET_USER -> userMapper.selectById(targetId) != null;
            case TARGET_TOPIC -> forumService.topicExists(targetId);
            case TARGET_TOPIC_REPLY -> forumService.replyExists(targetId);
            default -> false;
        };
        if (!exists) {
            throw new BizException(ErrorCode.PARAM_INVALID, "举报目标不存在或已删除");
        }
    }

    /** 举报成立后的处置：动态/评论软删除（含媒体引用），用户封禁 */
    private void applyRemoval(ReportEntity report) {
        switch (report.getTargetType()) {
            case TARGET_POST -> {
                PostEntity post = postMapper.selectById(report.getTargetId());
                if (post != null && post.getStatus() == 0) {
                    post.setStatus(1);
                    postMapper.updateById(post);
                    postMediaMapper.delete(new LambdaQueryWrapper<PostMediaEntity>()
                            .eq(PostMediaEntity::getPostId, post.getId()));
                }
            }
            case TARGET_COMMENT -> {
                CommentEntity comment = commentMapper.selectById(report.getTargetId());
                if (comment != null && comment.getStatus() == 0) {
                    comment.setStatus(1);
                    commentMapper.updateById(comment);
                }
            }
            case TARGET_USER -> userModerationService.banInternal(report.getTargetId(), null);
            case TARGET_TOPIC -> forumService.removeTopicForModeration(report.getTargetId());
            case TARGET_TOPIC_REPLY -> forumService.removeReplyForModeration(report.getTargetId());
            default -> {
            }
        }
    }

    private ReportView toReportView(ReportEntity r) {
        return new ReportView(r.getId(), r.getReporterId(), r.getTargetType(), r.getTargetId(),
                r.getReason(), r.getDescription(), r.getStatus(), r.getHandleNote(),
                r.getHandledAt() == null ? null : r.getHandledAt().toString(),
                r.getCreatedAt() == null ? null : r.getCreatedAt().toString());
    }

    private AppealView toAppealView(AppealEntity a) {
        return new AppealView(a.getId(), a.getUserId(), a.getDescription(), a.getStatus(),
                a.getHandleNote(),
                a.getHandledAt() == null ? null : a.getHandledAt().toString(),
                a.getCreatedAt() == null ? null : a.getCreatedAt().toString());
    }
}
