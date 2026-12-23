package com.fuzstar.backend.engagement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class CommunityInteractionService {
    private static final Pattern MENTION_PATTERN = Pattern.compile("@([a-zA-Z0-9_]{3,32})");

    private final CommunityPollMapper pollMapper;
    private final CommunityPollOptionMapper optionMapper;
    private final CommunityPollVoteMapper voteMapper;
    private final ConventionPhotoSpotMapper photoSpotMapper;
    private final ConventionMeetupMapper meetupMapper;
    private final ContentReactionMapper reactionMapper;
    private final DynamicConfigService configService;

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
        int maxOpts = Math.max(2, configService.getInt("engagement.poll.max_options"));
        if (optionLabels == null || optionLabels.size() < 2 || optionLabels.size() > maxOpts) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Poll options must be between 2 and " + maxOpts);
        }
        OffsetDateTime now = OffsetDateTime.now();
        CommunityPoll poll = new CommunityPoll();
        poll.setCreatorId(creatorId);
        poll.setTitle(title.trim());
        poll.setScopeType(scopeType == null || scopeType.isBlank() ? "GLOBAL" : scopeType.trim().toUpperCase(Locale.ROOT));
        poll.setScopeId(scopeId);
        poll.setCreatedAt(now);
        poll.setExpiresAt(now.plusHours(Math.max(1, durationHours)));
        pollMapper.insert(poll);

        List<CommunityPollOption> options = new ArrayList<>();
        int idx = 0;
        for (String label : optionLabels) {
            CommunityPollOption opt = new CommunityPollOption();
            opt.setPollId(poll.getId());
            opt.setLabel(label.trim());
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
        voteMapper.insert(vote);

        opt.setVoteCount((opt.getVoteCount() == null ? 0 : opt.getVoteCount()) + 1);
        optionMapper.updateById(opt);
    }

    public Map<String, Object> getPoll(Long pollId) {
        CommunityPoll poll = pollMapper.selectById(pollId);
        if (poll == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Poll not found");
        }
        List<CommunityPollOption> options = optionMapper.selectList(new LambdaQueryWrapper<CommunityPollOption>()
                .eq(CommunityPollOption::getPollId, pollId)
                .orderByAsc(CommunityPollOption::getSortOrder));
        return Map.of("poll", poll, "options", options);
    }

    // 10. Convention Photo Spots & Free Meetups
    @Transactional
    public ConventionPhotoSpot addPhotoSpot(Long conventionId, String title, String locationHint, String lightingNote, Long userId) {
        ConventionPhotoSpot spot = new ConventionPhotoSpot();
        spot.setConventionId(conventionId);
        spot.setTitle(title.trim());
        spot.setLocationHint(locationHint == null ? "" : locationHint.trim());
        spot.setLightingNote(lightingNote == null ? "" : lightingNote.trim());
        spot.setCreatedBy(userId);
        spot.setCreatedAt(OffsetDateTime.now());
        photoSpotMapper.insert(spot);
        return spot;
    }

    public List<ConventionPhotoSpot> listPhotoSpots(Long conventionId) {
        return photoSpotMapper.selectList(new LambdaQueryWrapper<ConventionPhotoSpot>()
                .eq(ConventionPhotoSpot::getConventionId, conventionId)
                .orderByDesc(ConventionPhotoSpot::getCreatedAt));
    }

    @Transactional
    public ConventionMeetup createMeetup(Long conventionId, String title, String location, String themeNote,
                                         OffsetDateTime meetAt, Long organizerId) {
        ConventionMeetup meetup = new ConventionMeetup();
        meetup.setConventionId(conventionId);
        meetup.setTitle(title.trim());
        meetup.setLocation(location.trim());
        meetup.setThemeNote(themeNote == null ? "" : themeNote.trim());
        meetup.setMeetAt(meetAt);
        meetup.setOrganizerId(organizerId);
        meetup.setCreatedAt(OffsetDateTime.now());
        meetupMapper.insert(meetup);
        return meetup;
    }

    public List<ConventionMeetup> listMeetups(Long conventionId) {
        return meetupMapper.selectList(new LambdaQueryWrapper<ConventionMeetup>()
                .eq(ConventionMeetup::getConventionId, conventionId)
                .orderByAsc(ConventionMeetup::getMeetAt));
    }

    // 11. Reactions & @mention parsing
    @Transactional
    public Map<String, Object> toggleReaction(String targetType, Long targetId, Long userId, String reactionCode) {
        String code = reactionCode.trim().toUpperCase(Locale.ROOT);
        Set<String> allowed = new HashSet<>();
        for (String c : configService.getCsvList("engagement.reactions.allowed_codes")) {
            if (c != null && !c.isBlank()) allowed.add(c.trim().toUpperCase(Locale.ROOT));
        }
        if (!allowed.contains(code)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported reaction code: " + code);
        }
        String type = targetType.trim().toUpperCase(Locale.ROOT);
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
        reactionMapper.insert(row);
        return Map.of("active", true, "reactionCode", code);
    }

    public Map<String, Long> summarizeReactions(String targetType, Long targetId) {
        String type = targetType.trim().toUpperCase(Locale.ROOT);
        List<ContentReaction> rows = reactionMapper.selectList(new LambdaQueryWrapper<ContentReaction>()
                .eq(ContentReaction::getTargetType, type)
                .eq(ContentReaction::getTargetId, targetId));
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
}
