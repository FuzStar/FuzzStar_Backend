package com.fuzstar.backend.forum.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.forum.mapper.ForumBoardMapper;
import com.fuzstar.backend.forum.mapper.ForumBoardModeratorMapper;
import com.fuzstar.backend.forum.mapper.ForumBoardSubscriptionMapper;
import com.fuzstar.backend.forum.model.ForumBoard;
import com.fuzstar.backend.forum.model.ForumBoardModerator;
import com.fuzstar.backend.forum.model.ForumBoardSubscription;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class ForumBoardService {

    private static final Set<String> SUB_LEVELS = Set.of("WATCHING", "TRACKING", "NORMAL", "MUTED");

    private final ForumBoardMapper boardMapper;
    private final ForumBoardModeratorMapper moderatorMapper;
    private final ForumBoardSubscriptionMapper subscriptionMapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public ForumBoardService(ForumBoardMapper boardMapper,
                             ForumBoardModeratorMapper moderatorMapper,
                             ForumBoardSubscriptionMapper subscriptionMapper,
                             DynamicConfigService configService,
                             AuditLogService auditLogService) {
        this.boardMapper = boardMapper;
        this.moderatorMapper = moderatorMapper;
        this.subscriptionMapper = subscriptionMapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    public void assertForumEnabled() {
        if (!configService.getBoolean("feature.forum.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Forum module is currently disabled");
        }
    }

    public List<ForumBoard> listBoards() {
        assertForumEnabled();
        return boardMapper.selectList(new LambdaQueryWrapper<ForumBoard>()
                .eq(ForumBoard::getIsArchived, false)
                .orderByAsc(ForumBoard::getSortOrder)
                .orderByAsc(ForumBoard::getId));
    }

    public ForumBoard getBoardBySlug(String slug) {
        assertForumEnabled();
        ForumBoard board = boardMapper.selectOne(new LambdaQueryWrapper<ForumBoard>()
                .eq(ForumBoard::getSlug, slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT)));
        if (board == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum board not found");
        }
        return board;
    }

    public ForumBoard requireBoard(Long boardId) {
        ForumBoard board = boardId == null ? null : boardMapper.selectById(boardId);
        if (board == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum board not found");
        }
        return board;
    }

    @Transactional
    public ForumBoard createBoard(String slug, String name, String description, String iconKey,
                                  Long parentId, int sortOrder, List<String> prefixes,
                                  int minTrustLevel, boolean allowAnonymous, boolean allowPolls,
                                  boolean allowWiki, boolean allowSolved, int defaultSlowModeSeconds,
                                  Long operatorId) {
        String cleanSlug = normalizeSlug(slug);
        ForumBoard existing = boardMapper.selectOne(new LambdaQueryWrapper<ForumBoard>()
                .eq(ForumBoard::getSlug, cleanSlug));
        if (existing != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Board slug already exists: " + cleanSlug);
        }
        if (parentId != null) {
            requireBoard(parentId);
        }
        int maxSlow = Math.max(0, configService.getInt("forum.slow_mode.max_seconds"));
        if (defaultSlowModeSeconds < 0 || defaultSlowModeSeconds > maxSlow) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "defaultSlowModeSeconds out of range");
        }
        OffsetDateTime now = OffsetDateTime.now();
        ForumBoard board = new ForumBoard();
        board.setParentId(parentId);
        board.setSlug(cleanSlug);
        board.setName(name.trim());
        board.setDescription(description == null ? "" : description.trim());
        board.setIconKey(iconKey == null || iconKey.isBlank() ? "message-square" : iconKey.trim());
        board.setSortOrder(sortOrder);
        board.setPrefixes(prefixes == null ? List.of() : prefixes.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList());
        board.setMinTrustLevel(Math.max(0, Math.min(4, minTrustLevel)));
        board.setAllowAnonymous(allowAnonymous);
        board.setAllowPolls(allowPolls);
        board.setAllowWiki(allowWiki);
        board.setAllowSolved(allowSolved);
        board.setDefaultSlowModeSeconds(defaultSlowModeSeconds);
        board.setIsArchived(false);
        board.setTopicCount(0);
        board.setPostCount(0);
        board.setCreatedAt(now);
        board.setUpdatedAt(now);
        boardMapper.insert(board);

        if (auditLogService != null) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("slug", cleanSlug);
            detail.put("name", board.getName());
            auditLogService.record(operatorId, "FORUM_BOARD_CREATED", "FORUM_BOARD", board.getId(), detail, null);
        }
        return board;
    }

    @Transactional
    public ForumBoard updateBoard(Long boardId, String name, String description, List<String> prefixes,
                                  Integer minTrustLevel, Boolean allowAnonymous, Boolean allowPolls,
                                  Boolean allowWiki, Boolean allowSolved, Integer defaultSlowModeSeconds,
                                  Boolean isArchived, Long operatorId) {
        ForumBoard board = requireBoard(boardId);
        if (name != null && !name.isBlank()) board.setName(name.trim());
        if (description != null) board.setDescription(description.trim());
        if (prefixes != null) {
            board.setPrefixes(prefixes.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList());
        }
        if (minTrustLevel != null) board.setMinTrustLevel(Math.max(0, Math.min(4, minTrustLevel)));
        if (allowAnonymous != null) board.setAllowAnonymous(allowAnonymous);
        if (allowPolls != null) board.setAllowPolls(allowPolls);
        if (allowWiki != null) board.setAllowWiki(allowWiki);
        if (allowSolved != null) board.setAllowSolved(allowSolved);
        if (defaultSlowModeSeconds != null) {
            int maxSlow = Math.max(0, configService.getInt("forum.slow_mode.max_seconds"));
            if (defaultSlowModeSeconds < 0 || defaultSlowModeSeconds > maxSlow) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "defaultSlowModeSeconds out of range");
            }
            board.setDefaultSlowModeSeconds(defaultSlowModeSeconds);
        }
        if (isArchived != null) board.setIsArchived(isArchived);
        board.setUpdatedAt(OffsetDateTime.now());
        boardMapper.updateById(board);
        if (auditLogService != null) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("slug", board.getSlug());
            auditLogService.record(operatorId, "FORUM_BOARD_UPDATED", "FORUM_BOARD", board.getId(), detail, null);
        }
        return board;
    }

    @Transactional
    public void grantModerator(Long boardId, Long userId, Long operatorId) {
        requireBoard(boardId);
        ForumBoardModerator existing = moderatorMapper.selectOne(new LambdaQueryWrapper<ForumBoardModerator>()
                .eq(ForumBoardModerator::getBoardId, boardId)
                .eq(ForumBoardModerator::getUserId, userId));
        if (existing == null) {
            ForumBoardModerator mod = new ForumBoardModerator();
            mod.setBoardId(boardId);
            mod.setUserId(userId);
            mod.setGrantedBy(operatorId);
            mod.setCreatedAt(OffsetDateTime.now());
            moderatorMapper.insert(mod);
        }
        if (auditLogService != null) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("userId", userId);
            auditLogService.record(operatorId, "FORUM_MOD_GRANTED", "FORUM_BOARD", boardId, detail, null);
        }
    }

    @Transactional
    public void revokeModerator(Long boardId, Long userId, Long operatorId) {
        moderatorMapper.delete(new LambdaQueryWrapper<ForumBoardModerator>()
                .eq(ForumBoardModerator::getBoardId, boardId)
                .eq(ForumBoardModerator::getUserId, userId));
        if (auditLogService != null) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("userId", userId);
            auditLogService.record(operatorId, "FORUM_MOD_REVOKED", "FORUM_BOARD", boardId, detail, null);
        }
    }

    public boolean canModerateBoard(Long userId, String role, Long boardId) {
        if (userId == null) {
            return false;
        }
        if ("ADMIN".equalsIgnoreCase(role) || "MODERATOR".equalsIgnoreCase(role)) {
            return true;
        }
        if (boardId == null) {
            return false;
        }
        Long count = moderatorMapper.selectCount(new LambdaQueryWrapper<ForumBoardModerator>()
                .eq(ForumBoardModerator::getBoardId, boardId)
                .eq(ForumBoardModerator::getUserId, userId));
        return count != null && count > 0;
    }

    public void assertCanModerateBoard(Long userId, String role, Long boardId) {
        if (!canModerateBoard(userId, role, boardId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Board moderator permission required");
        }
    }

    @Transactional
    public ForumBoardSubscription setBoardSubscription(Long boardId, Long userId, String level) {
        assertForumEnabled();
        requireBoard(boardId);
        String norm = level == null ? "" : level.trim().toUpperCase(Locale.ROOT);
        if (!SUB_LEVELS.contains(norm)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported subscription level");
        }
        ForumBoardSubscription existing = subscriptionMapper.selectOne(new LambdaQueryWrapper<ForumBoardSubscription>()
                .eq(ForumBoardSubscription::getBoardId, boardId)
                .eq(ForumBoardSubscription::getUserId, userId));
        if (existing == null) {
            ForumBoardSubscription sub = new ForumBoardSubscription();
            sub.setBoardId(boardId);
            sub.setUserId(userId);
            sub.setLevel(norm);
            sub.setCreatedAt(OffsetDateTime.now());
            subscriptionMapper.insert(sub);
            return sub;
        }
        subscriptionMapper.delete(new LambdaQueryWrapper<ForumBoardSubscription>()
                .eq(ForumBoardSubscription::getBoardId, boardId)
                .eq(ForumBoardSubscription::getUserId, userId));
        existing.setLevel(norm);
        existing.setCreatedAt(OffsetDateTime.now());
        subscriptionMapper.insert(existing);
        return existing;
    }

    public List<ForumBoardSubscription> listBoardWatchers(Long boardId) {
        return subscriptionMapper.selectList(new LambdaQueryWrapper<ForumBoardSubscription>()
                .eq(ForumBoardSubscription::getBoardId, boardId)
                .eq(ForumBoardSubscription::getLevel, "WATCHING")
                .last("LIMIT 200"));
    }

    private static String normalizeSlug(String slug) {
        if (slug == null || !slug.trim().matches("^[a-zA-Z0-9-]{2,64}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid board slug");
        }
        return slug.trim().toLowerCase(Locale.ROOT);
    }
}
