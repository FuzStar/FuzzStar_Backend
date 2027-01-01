package com.fuzstar.backend.forum.enhanced.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.forum.enhanced.mapper.ForumPostDraftMapper;
import com.fuzstar.backend.forum.enhanced.mapper.ForumPostEditRevisionMapper;
import com.fuzstar.backend.forum.enhanced.mapper.ForumThreadSubscriptionMapper;
import com.fuzstar.backend.forum.enhanced.model.ForumPostDraft;
import com.fuzstar.backend.forum.enhanced.model.ForumPostEditRevision;
import com.fuzstar.backend.forum.enhanced.model.ForumThreadSubscription;
import com.fuzstar.backend.forum.mapper.ForumPostRevisionMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicSubscriptionMapper;
import com.fuzstar.backend.forum.model.ForumPostRevision;
import com.fuzstar.backend.forum.model.ForumTopicSubscription;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ForumEnhancedService {

    private static final String EDIT_LOCK_PREFIX = "forum:edit_lock:";
    private static final Set<String> VALID_NOTIFY_MODES = Set.of("ALL", "MENTIONS", "MUTED");

    private final ForumPostDraftMapper draftMapper;
    private final ForumPostEditRevisionMapper revisionMapper;
    private final ForumThreadSubscriptionMapper subscriptionMapper;
    private final DynamicConfigService configService;
    private final StringRedisTemplate redisTemplate;
    @Autowired(required = false)
    private ForumPostRevisionMapper legacyRevisionMapper;
    @Autowired(required = false)
    private ForumTopicMapper forumTopicMapper;
    @Autowired(required = false)
    private ForumTopicSubscriptionMapper legacyTopicSubMapper;

    public ForumEnhancedService(ForumPostDraftMapper draftMapper,
                                ForumPostEditRevisionMapper revisionMapper,
                                ForumThreadSubscriptionMapper subscriptionMapper,
                                DynamicConfigService configService,
                                StringRedisTemplate redisTemplate) {
        this.draftMapper = draftMapper;
        this.revisionMapper = revisionMapper;
        this.subscriptionMapper = subscriptionMapper;
        this.configService = configService;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public ForumPostDraft saveDraft(Long userId, Long draftId, Long threadId, Long boardId,
                                    String title, String contentHtml, String contentText) {
        OffsetDateTime now = OffsetDateTime.now();
        if (draftId != null) {
            ForumPostDraft existing = draftMapper.selectById(draftId);
            if (existing == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Draft not found");
            }
            if (!existing.getUserId().equals(userId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot edit another user's draft");
            }
            existing.setThreadId(threadId);
            existing.setBoardId(boardId);
            existing.setTitle(title == null ? "" : title.trim());
            existing.setContentHtml(contentHtml == null ? "" : contentHtml);
            existing.setContentText(contentText == null ? "" : contentText);
            existing.setUpdatedAt(now);
            draftMapper.updateById(existing);
            return existing;
        }
        int maxDrafts = Math.max(1, configService.getInt("forum.draft.autosave_max_per_user", 20));
        Long count = draftMapper.selectCount(new LambdaQueryWrapper<ForumPostDraft>()
                .eq(ForumPostDraft::getUserId, userId));
        if (count != null && count >= maxDrafts) {
            throw new BusinessException(ErrorCode.CONFLICT, "Draft limit reached: " + maxDrafts);
        }
        ForumPostDraft draft = new ForumPostDraft();
        draft.setUserId(userId);
        draft.setThreadId(threadId);
        draft.setBoardId(boardId);
        draft.setTitle(title == null ? "" : title.trim());
        draft.setContentHtml(contentHtml == null ? "" : contentHtml);
        draft.setContentText(contentText == null ? "" : contentText);
        draft.setCreatedAt(now);
        draft.setUpdatedAt(now);
        draftMapper.insert(draft);
        return draft;
    }

    public List<ForumPostDraft> listMyDrafts(Long userId) {
        return draftMapper.selectList(new LambdaQueryWrapper<ForumPostDraft>()
                .eq(ForumPostDraft::getUserId, userId)
                .orderByDesc(ForumPostDraft::getUpdatedAt)
                .last("LIMIT 100"));
    }

    @Transactional
    public void deleteDraft(Long userId, Long draftId) {
        ForumPostDraft existing = draftMapper.selectById(draftId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Draft not found");
        }
        if (!existing.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot delete another user's draft");
        }
        draftMapper.deleteById(draftId);
    }

    public Map<String, Object> acquireEditLock(Long postId, Long userId) {
        int ttlSeconds = Math.max(30, configService.getInt("forum.edit_lock.ttl_seconds", 300));
        String key = EDIT_LOCK_PREFIX + postId;
        String current = redisTemplate.opsForValue().get(key);
        if (current != null && !current.equals(String.valueOf(userId))) {
            throw new BusinessException(ErrorCode.CONFLICT, "Post is currently being edited by another user");
        }
        redisTemplate.opsForValue().set(key, String.valueOf(userId), Duration.ofSeconds(ttlSeconds));
        return Map.of("postId", postId, "lockedBy", userId, "ttlSeconds", ttlSeconds);
    }

    public void assertNotLockedByOther(Long postId, Long userId) {
        if (postId == null || userId == null) {
            return;
        }
        String current = redisTemplate.opsForValue().get(EDIT_LOCK_PREFIX + postId);
        if (current != null && !current.equals(String.valueOf(userId))) {
            throw new BusinessException(ErrorCode.CONFLICT, "Post is currently locked for editing by another user");
        }
    }

    public void releaseEditLock(Long postId, Long userId, boolean isAdmin) {
        String key = EDIT_LOCK_PREFIX + postId;
        String current = redisTemplate.opsForValue().get(key);
        if (current == null) {
            return;
        }
        if (!isAdmin && !current.equals(String.valueOf(userId))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot release another user's edit lock");
        }
        redisTemplate.delete(key);
    }

    @Transactional
    public ForumPostEditRevision recordRevision(Long postId, Long editorId, String title, String contentHtml, String diffSummary) {
        List<ForumPostEditRevision> existing = listRevisions(postId);
        int nextVersion = existing.isEmpty() ? 1 : existing.get(0).getVersionNo() + 1;
        ForumPostEditRevision rev = new ForumPostEditRevision();
        rev.setPostId(postId);
        rev.setEditorId(editorId);
        rev.setVersionNo(nextVersion);
        rev.setTitle(title == null ? "" : title.trim());
        rev.setContentHtml(contentHtml == null ? "" : contentHtml);
        rev.setDiffSummary(diffSummary == null ? "" : diffSummary.trim());
        rev.setCreatedAt(OffsetDateTime.now());
        revisionMapper.insert(rev);

        int maxKept = Math.max(5, configService.getInt("forum.revision.max_kept", 30));
        if (existing.size() + 1 > maxKept) {
            for (int i = maxKept - 1; i < existing.size(); i++) {
                revisionMapper.deleteById(existing.get(i).getId());
            }
        }
        return rev;
    }

    public List<ForumPostEditRevision> listRevisions(Long postId) {
        List<ForumPostEditRevision> v2 = revisionMapper.selectList(new LambdaQueryWrapper<ForumPostEditRevision>()
                .eq(ForumPostEditRevision::getPostId, postId)
                .orderByDesc(ForumPostEditRevision::getVersionNo)
                .last("LIMIT 100"));
        if ((v2 == null || v2.isEmpty()) && legacyRevisionMapper != null) {
            List<ForumPostRevision> v1 = legacyRevisionMapper.selectList(new LambdaQueryWrapper<ForumPostRevision>()
                    .eq(ForumPostRevision::getPostId, postId)
                    .orderByDesc(ForumPostRevision::getRevisionNumber)
                    .last("LIMIT 100"));
            if (v1 != null && !v1.isEmpty()) {
                return v1.stream().map(r -> {
                    ForumPostEditRevision mapped = new ForumPostEditRevision();
                    mapped.setId(r.getId());
                    mapped.setPostId(r.getPostId());
                    mapped.setEditorId(r.getEditorUserId());
                    mapped.setVersionNo(r.getRevisionNumber());
                    mapped.setTitle("");
                    mapped.setContentHtml(r.getNewContentMd() == null ? "" : r.getNewContentMd());
                    mapped.setDiffSummary(r.getEditReason() == null ? "" : r.getEditReason());
                    mapped.setCreatedAt(r.getCreatedAt());
                    return mapped;
                }).toList();
            }
        }
        return v2 == null ? List.of() : v2;
    }

    @Transactional
    public ForumThreadSubscription subscribeThread(Long userId, Long threadId, String rawMode) {
        String mode = (rawMode == null || rawMode.isBlank()) ? "ALL" : rawMode.trim().toUpperCase();
        if (!VALID_NOTIFY_MODES.contains(mode)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid notifyMode: " + mode);
        }
        OffsetDateTime now = OffsetDateTime.now();
        ForumThreadSubscription sub = subscriptionMapper.selectOne(new LambdaQueryWrapper<ForumThreadSubscription>()
                .eq(ForumThreadSubscription::getThreadId, threadId)
                .eq(ForumThreadSubscription::getUserId, userId));
        if (sub != null) {
            sub.setNotifyMode(mode);
            sub.setUpdatedAt(now);
            subscriptionMapper.updateById(sub);
        } else {
            sub = new ForumThreadSubscription();
            sub.setThreadId(threadId);
            sub.setUserId(userId);
            sub.setNotifyMode(mode);
            sub.setCreatedAt(now);
            sub.setUpdatedAt(now);
            subscriptionMapper.insert(sub);
        }
        syncLegacyTopicSubscription(userId, threadId, mode, now);
        return sub;
    }

    @Transactional
    public void unsubscribeThread(Long userId, Long threadId) {
        subscriptionMapper.delete(new LambdaQueryWrapper<ForumThreadSubscription>()
                .eq(ForumThreadSubscription::getThreadId, threadId)
                .eq(ForumThreadSubscription::getUserId, userId));
        if (legacyTopicSubMapper != null) {
            legacyTopicSubMapper.delete(new LambdaQueryWrapper<ForumTopicSubscription>()
                    .eq(ForumTopicSubscription::getTopicId, threadId)
                    .eq(ForumTopicSubscription::getUserId, userId));
        }
    }

    public List<ForumThreadSubscription> listMySubscriptions(Long userId) {
        return subscriptionMapper.selectList(new LambdaQueryWrapper<ForumThreadSubscription>()
                .eq(ForumThreadSubscription::getUserId, userId)
                .orderByDesc(ForumThreadSubscription::getUpdatedAt)
                .last("LIMIT 200"));
    }

    private void syncLegacyTopicSubscription(Long userId, Long threadId, String v2Mode, OffsetDateTime now) {
        if (legacyTopicSubMapper == null || forumTopicMapper == null || forumTopicMapper.selectById(threadId) == null) {
            return;
        }
        String level = switch (v2Mode) {
            case "ALL" -> "WATCHING";
            case "MENTIONS" -> "TRACKING";
            default -> "MUTED";
        };
        legacyTopicSubMapper.delete(new LambdaQueryWrapper<ForumTopicSubscription>()
                .eq(ForumTopicSubscription::getTopicId, threadId)
                .eq(ForumTopicSubscription::getUserId, userId));
        ForumTopicSubscription legacy = new ForumTopicSubscription();
        legacy.setTopicId(threadId);
        legacy.setUserId(userId);
        legacy.setLevel(level);
        legacy.setUpdatedAt(now);
        legacyTopicSubMapper.insert(legacy);
    }
}
