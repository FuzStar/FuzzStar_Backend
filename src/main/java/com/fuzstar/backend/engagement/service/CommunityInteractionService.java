package com.fuzstar.backend.engagement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class CommunityInteractionService {
    private static final Pattern MENTION_PATTERN = Pattern.compile("@([a-zA-Z0-9_]{3,32})");
    private static final Set<String> POLL_SCOPES = Set.of("GLOBAL", "ARTWORK", "ANNOUNCEMENT");
    private static final Set<String> REACTION_TARGETS = Set.of("ARTWORK", "COMMENT");

    private final CommunityPollMapper pollMapper;
    private final CommunityPollOptionMapper optionMapper;
    private final CommunityPollVoteMapper voteMapper;
    private final ConventionPhotoSpotMapper photoSpotMapper;
    private final ConventionMeetupMapper meetupMapper;
    private final ContentReactionMapper reactionMapper;
    private final DynamicConfigService configService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AbacPolicyEngine abac;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CommentMapper commentMapper;

    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private ConventionMapper conventionMapper;

    public CommunityInteractionService(CommunityPollMapper pollMapper,
                                       CommunityPollOptionMapper optionMapper,
                                       CommunityPollVoteMapper voteMapper,
                                       ConventionPhotoSpotMapper photoSpotMapper,
                                       ConventionMeetupMapper meetupMapper,
                                       ContentReactionMapper reactionMapper,
                                       DynamicConfigService configService) {
        this.pollMapper = pollMapper;
        this.optionMapper = optionMapper;
        this.voteMapper = voteMapper;
        this.photoSpotMapper = photoSpotMapper;
        this.meetupMapper = meetupMapper;
        this.reactionMapper = reactionMapper;
        this.configService = configService;
    }

    // 9. Community Polls
    @Transactional
    public Map<String, Object> createPoll(Long creatorId, String title, String scopeType, Long scopeId,
                                          List<String> optionLabels, int durationHours) {
        if (!configService.getBoolean("feature.polls.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Community polls are disabled");
        }
        String scope = scopeType == null || scopeType.isBlank()
                ? "GLOBAL" : scopeType.trim().toUpperCase(Locale.ROOT);
        if (!POLL_SCOPES.contains(scope)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported poll scopeType");
        }
        if (!"GLOBAL".equals(scope) && (scopeId == null || scopeId <= 0)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "scopeId is required for scoped polls");
        }
        int maxOpts = Math.min(20, Math.max(2, configService.getInt("engagement.poll.max_options")));
        if (optionLabels == null || optionLabels.size() < 2 || optionLabels.size() > maxOpts) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Poll options must be between 2 and " + maxOpts);
        }
        String cleanTitle = cleanText(title, 160, "title", false);
        List<String> cleanLabels = new ArrayList<>();
        for (String label : optionLabels) {
            cleanLabels.add(cleanText(label, 120, "option label", false));
        }
        if (safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                    cleanTitle + " " + String.join(" ", cleanLabels));
            if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
        }
        OffsetDateTime now = OffsetDateTime.now();
        int effectiveHours = Math.max(1, Math.min(720, durationHours));
        CommunityPoll poll = new CommunityPoll();
        poll.setCreatorId(creatorId);
        poll.setTitle(cleanTitle);
        poll.setScopeType(scope);
        poll.setScopeId(scopeId);
        poll.setCreatedAt(now);
        poll.setExpiresAt(now.plusHours(effectiveHours));
        pollMapper.insert(poll);

        List<CommunityPollOption> options = new ArrayList<>();
        int idx = 0;
        for (String label : cleanLabels) {
            CommunityPollOption opt = new CommunityPollOption();
            opt.setPollId(poll.getId());
            opt.setLabel(label);
            opt.setVoteCount(0);
            opt.setSortOrder(idx++);
            optionMapper.insert(opt);
            options.add(opt);
        }
        return Map.of("poll", poll, "options", options);
    }

    @Transactional
    public void vote(Long pollId, Long optionId, Long userId) {
        CommunityPoll poll = pollMapper.selectById(pollId);
        if (poll == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Poll not found");
        }
        if (poll.getExpiresAt() != null && poll.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Poll has ended");
        }
        CommunityPollOption opt = optionMapper.selectById(optionId);
        if (opt == null || !pollId.equals(opt.getPollId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Poll option not found");
        }
        Long existing = voteMapper.selectCount(new LambdaQueryWrapper<CommunityPollVote>()
                .eq(CommunityPollVote::getPollId, pollId)
                .eq(CommunityPollVote::getUserId, userId));
        if (existing != null && existing > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "You have already voted in this poll");
        }
        CommunityPollVote vote = new CommunityPollVote();
        vote.setPollId(pollId);
        vote.setOptionId(optionId);
        vote.setUserId(userId);
        vote.setCreatedAt(OffsetDateTime.now());
        try {
            voteMapper.insert(vote);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CONFLICT, "You have already voted in this poll");
        }

        // Atomic increment avoids lost updates when multiple users vote concurrently.
        optionMapper.update(null, new LambdaUpdateWrapper<CommunityPollOption>()
                .setSql("vote_count = vote_count + 1")
                .eq(CommunityPollOption::getId, optionId));
        opt.setVoteCount((opt.getVoteCount() == null ? 0 : opt.getVoteCount()) + 1);
    }

    public Map<String, Object> getPoll(Long pollId) {
        CommunityPoll poll = pollMapper.selectById(pollId);
        if (poll == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Poll not found");
        }
        List<CommunityPollOption> options = optionMapper.selectList(new LambdaQueryWrapper<CommunityPollOption>()
                .eq(CommunityPollOption::getPollId, pollId)
                .orderByAsc(CommunityPollOption::getSortOrder)
                .last("LIMIT 50"));
        return Map.of("poll", poll, "options", options);
    }

    // 10. Convention Photo Spots & Free Meetups
    @Transactional
    public ConventionPhotoSpot addPhotoSpot(Long conventionId, String title, String locationHint, String lightingNote, Long userId) {
        assertConventionPublished(conventionId);
        String cleanTitle = cleanText(title, 120, "title", false);
        String cleanHint = cleanText(locationHint, 200, "locationHint", true);
        String cleanLighting = cleanText(lightingNote, 200, "lightingNote", true);
        if (safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                    cleanTitle + " " + cleanHint + " " + cleanLighting);
            if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
        }
        ConventionPhotoSpot spot = new ConventionPhotoSpot();
        spot.setConventionId(conventionId);
        spot.setTitle(cleanTitle);
        spot.setLocationHint(cleanHint);
        spot.setLightingNote(cleanLighting);
        spot.setCreatedBy(userId);
        spot.setCreatedAt(OffsetDateTime.now());
        photoSpotMapper.insert(spot);
        return spot;
    }

    public List<ConventionPhotoSpot> listPhotoSpots(Long conventionId) {
        return photoSpotMapper.selectList(new LambdaQueryWrapper<ConventionPhotoSpot>()
                .eq(ConventionPhotoSpot::getConventionId, conventionId)
                .orderByDesc(ConventionPhotoSpot::getCreatedAt)
                .last("LIMIT 200"));
    }

    @Transactional
    public ConventionMeetup createMeetup(Long conventionId, String title, String location, String themeNote,
                                         OffsetDateTime meetAt, Long organizerId) {
        assertConventionPublished(conventionId);
        if (meetAt == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "meetAt is required");
        }
        if (meetAt.isBefore(OffsetDateTime.now().minusMinutes(5))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "meetAt must be in the future");
        }
        String cleanTitle = cleanText(title, 160, "title", false);
        String cleanLocation = cleanText(location, 160, "location", false);
        String cleanTheme = cleanText(themeNote, 300, "themeNote", true);
        if (safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                    cleanTitle + " " + cleanLocation + " " + cleanTheme);
            if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
        }
        ConventionMeetup meetup = new ConventionMeetup();
        meetup.setConventionId(conventionId);
        meetup.setTitle(cleanTitle);
        meetup.setLocation(cleanLocation);
        meetup.setThemeNote(cleanTheme);
        meetup.setMeetAt(meetAt);
        meetup.setOrganizerId(organizerId);
        meetup.setCreatedAt(OffsetDateTime.now());
        meetupMapper.insert(meetup);
        return meetup;
    }

    public List<ConventionMeetup> listMeetups(Long conventionId) {
        return meetupMapper.selectList(new LambdaQueryWrapper<ConventionMeetup>()
                .eq(ConventionMeetup::getConventionId, conventionId)
                .orderByAsc(ConventionMeetup::getMeetAt)
                .last("LIMIT 200"));
    }

    // 11. Reactions & @mention parsing
    @Transactional
    public Map<String, Object> toggleReaction(String targetType, Long targetId, Long userId, String reactionCode) {
        if (reactionCode == null || reactionCode.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "reactionCode is required");
        }
        String code = reactionCode.trim().toUpperCase(Locale.ROOT);
        Set<String> allowed = new HashSet<>();
        for (String c : configService.getCsvList("engagement.reactions.allowed_codes")) {
            if (c != null && !c.isBlank()) allowed.add(c.trim().toUpperCase(Locale.ROOT));
        }
        if (code.length() > 24 || !allowed.contains(code)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported reaction code: " + code);
        }
        String type = normalizeReactionTarget(targetType);
        if (targetId == null || targetId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetId is required");
        }
        assertReactionTargetVisible(type, targetId, userId);
        ContentReaction existing = reactionMapper.selectOne(new LambdaQueryWrapper<ContentReaction>()
                .eq(ContentReaction::getTargetType, type)
                .eq(ContentReaction::getTargetId, targetId)
                .eq(ContentReaction::getUserId, userId)
                .eq(ContentReaction::getReactionCode, code)
                .last("LIMIT 1"));
        if (existing != null) {
            reactionMapper.deleteById(existing.getId());
            return Map.of("active", false, "reactionCode", code);
        }
        ContentReaction row = new ContentReaction();
        row.setTargetType(type);
        row.setTargetId(targetId);
        row.setUserId(userId);
        row.setReactionCode(code);
        row.setCreatedAt(OffsetDateTime.now());
        try {
            reactionMapper.insert(row);
        } catch (DuplicateKeyException e) {
            // Concurrent toggle inserted the same reaction; treat as already active.
            return Map.of("active", true, "reactionCode", code);
        }
        return Map.of("active", true, "reactionCode", code);
    }

    public Map<String, Long> summarizeReactions(String targetType, Long targetId) {
        String type = normalizeReactionTarget(targetType);
        List<ContentReaction> rows = reactionMapper.selectList(new LambdaQueryWrapper<ContentReaction>()
                .eq(ContentReaction::getTargetType, type)
                .eq(ContentReaction::getTargetId, targetId)
                .last("LIMIT 5000"));
        Map<String, Long> counts = new LinkedHashMap<>();
        for (ContentReaction r : rows) {
            counts.merge(r.getReactionCode(), 1L, Long::sum);
        }
        return counts;
    }

    public static Set<String> extractMentionedUsernames(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        Set<String> usernames = new LinkedHashSet<>();
        Matcher m = MENTION_PATTERN.matcher(text);
        while (m.find()) {
            usernames.add(m.group(1));
        }
        return usernames;
    }

    private String normalizeReactionTarget(String targetType) {
        if (targetType == null || targetType.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetType is required");
        }
        String type = targetType.trim().toUpperCase(Locale.ROOT);
        if (!REACTION_TARGETS.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported reaction targetType");
        }
        return type;
    }

    private void assertConventionPublished(Long conventionId) {
        if (conventionId == null || conventionId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "conventionId is required");
        }
        if (conventionMapper != null) {
            Convention convention = conventionMapper.selectById(conventionId);
            if (convention == null || !"PUBLISHED".equalsIgnoreCase(convention.getStatus())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Convention not found or not published");
            }
        }
    }

    private String cleanText(String input, int maxLength, String field, boolean allowEmpty) {
        String raw = input == null ? "" : input;
        String cleaned = safety != null ? safety.sanitizePlainText(raw) : raw;
        cleaned = cleaned.trim();
        if (!allowEmpty && cleaned.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        if (cleaned.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " exceeds maximum length");
        }
        return cleaned;
    }

    private void assertReactionTargetVisible(String type, Long targetId, Long userId) {
        if ("ARTWORK".equals(type) && artworkMapper != null) {
            Artwork artwork = artworkMapper.selectById(targetId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (abac != null) {
                abac.assertCanViewArtwork(userId, null, artwork.getAuthorUserId(),
                        artwork.getVisibility(), artwork.getModerationStatus(), artwork.getPublishStatus());
                abac.assertNotBlocked(userId, artwork.getAuthorUserId());
            }
        } else if ("COMMENT".equals(type) && commentMapper != null) {
            Comment comment = commentMapper.selectById(targetId);
            if (comment == null || comment.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Comment not found");
            }
            if (abac != null) {
                abac.assertNotBlocked(userId, comment.getAuthorUserId());
            }
        }
    }
}