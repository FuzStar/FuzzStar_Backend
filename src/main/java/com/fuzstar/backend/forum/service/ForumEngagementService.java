package com.fuzstar.backend.forum.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.forum.mapper.ForumBookmarkMapper;
import com.fuzstar.backend.forum.mapper.ForumDraftMapper;
import com.fuzstar.backend.forum.mapper.ForumPollMapper;
import com.fuzstar.backend.forum.mapper.ForumPollVoteMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicReadStateMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicSubscriptionMapper;
import com.fuzstar.backend.forum.model.ForumBookmark;
import com.fuzstar.backend.forum.model.ForumDraft;
import com.fuzstar.backend.forum.model.ForumPoll;
import com.fuzstar.backend.forum.model.ForumPollVote;
import com.fuzstar.backend.forum.model.ForumTopic;
import com.fuzstar.backend.forum.model.ForumTopicReadState;
import com.fuzstar.backend.forum.model.ForumTopicSubscription;
import com.fuzstar.backend.social.service.NotificationService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ForumEngagementService {

    private static final Set<String> SUB_LEVELS = Set.of("WATCHING", "TRACKING", "NORMAL", "MUTED");

    private final ForumTopicReadStateMapper readStateMapper;
    private final ForumTopicSubscriptionMapper subscriptionMapper;
    private final ForumBookmarkMapper bookmarkMapper;
    private final ForumDraftMapper draftMapper;
    private final ForumPollMapper pollMapper;
    private final ForumPollVoteMapper pollVoteMapper;
    private final ForumTopicMapper topicMapper;
    private final ForumTrustLevelService trustLevelService;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private NotificationService notificationService;

    public ForumEngagementService(ForumTopicReadStateMapper readStateMapper,
                                  ForumTopicSubscriptionMapper subscriptionMapper,
                                  ForumBookmarkMapper bookmarkMapper,
                                  ForumDraftMapper draftMapper,
                                  ForumPollMapper pollMapper,
                                  ForumPollVoteMapper pollVoteMapper,
                                  ForumTopicMapper topicMapper,
                                  ForumTrustLevelService trustLevelService,
                                  DynamicConfigService configService,
                                  JsonMapper jsonMapper) {
        this.readStateMapper = readStateMapper;
        this.subscriptionMapper = subscriptionMapper;
        this.bookmarkMapper = bookmarkMapper;
        this.draftMapper = draftMapper;
        this.pollMapper = pollMapper;
        this.pollVoteMapper = pollVoteMapper;
        this.topicMapper = topicMapper;
        this.trustLevelService = trustLevelService;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public ForumTopicReadState updateReadState(Long topicId, Long userId, int lastReadPostNumber) {
        ForumTopic topic = topicMapper.selectById(topicId);
        if (topic == null || topic.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum topic not found");
        }
        int clamped = Math.max(0, Math.min(lastReadPostNumber,
                topic.getLastPostNumber() == null ? 1 : topic.getLastPostNumber()));
        ForumTopicReadState prev = readStateMapper.selectOne(new LambdaQueryWrapper<ForumTopicReadState>()
                .eq(ForumTopicReadState::getTopicId, topicId)
                .eq(ForumTopicReadState::getUserId, userId));
        int prevNum = prev == null || prev.getLastReadPostNumber() == null ? 0 : prev.getLastReadPostNumber();
        readStateMapper.upsert(topicId, userId, clamped);
        if (clamped > prevNum) {
            trustLevelService.recordActivity(userId, prev == null ? 1 : 0, clamped - prevNum, 0, 0);
        }
        ForumTopicReadState res = new ForumTopicReadState();
        res.setTopicId(topicId);
        res.setUserId(userId);
        res.setLastReadPostNumber(Math.max(prevNum, clamped));
        res.setUpdatedAt(OffsetDateTime.now());
        return res;
    }

    public ForumTopicSubscription setTopicSubscription(Long topicId, Long userId, String level) {
        String norm = level == null ? "" : level.trim().toUpperCase(Locale.ROOT);
        if (!SUB_LEVELS.contains(norm)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported subscription level");
        }
        ForumTopic topic = topicMapper.selectById(topicId);
        if (topic == null || topic.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum topic not found");
        }
        subscriptionMapper.upsert(topicId, userId, norm);
        ForumTopicSubscription s = new ForumTopicSubscription();
        s.setTopicId(topicId);
        s.setUserId(userId);
        s.setLevel(norm);
        s.setUpdatedAt(OffsetDateTime.now());
        return s;
    }

    @Transactional
    public ForumBookmark createBookmark(Long userId, Long topicId, Long postId, String note, OffsetDateTime remindAt) {
        ForumTopic topic = topicMapper.selectById(topicId);
        if (topic == null || topic.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum topic not found");
        }
        int maxBookmarks = configService.getInt("forum.bookmarks.max_per_user");
        Long count = bookmarkMapper.selectCount(new LambdaQueryWrapper<ForumBookmark>()
                .eq(ForumBookmark::getUserId, userId));
        if (count != null && count >= maxBookmarks) {
            throw new BusinessException(ErrorCode.CONFLICT, "Maximum forum bookmarks reached");
        }
        ForumBookmark b = new ForumBookmark();
        b.setUserId(userId);
        b.setTopicId(topicId);
        b.setPostId(postId);
        b.setNote(note == null ? "" : note.trim());
        b.setRemindAt(remindAt);
        b.setCreatedAt(OffsetDateTime.now());
        bookmarkMapper.insert(b);
        return b;
    }

    public List<ForumBookmark> listBookmarks(Long userId) {
        return bookmarkMapper.selectList(new LambdaQueryWrapper<ForumBookmark>()
                .eq(ForumBookmark::getUserId, userId)
                .orderByDesc(ForumBookmark::getCreatedAt)
                .last("LIMIT 200"));
    }

    @Transactional
    public void deleteBookmark(Long bookmarkId, Long userId) {
        ForumBookmark b = bookmarkMapper.selectById(bookmarkId);
        if (b == null || !Objects.equals(b.getUserId(), userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Bookmark not found");
        }
        bookmarkMapper.deleteById(bookmarkId);
    }

    @Scheduled(fixedDelay = 60_000L)
    @SchedulerLock(name = "forumBookmarkRemindersJob", lockAtMostFor = "PT2M")
    public void dispatchDueBookmarkReminders() {
        OffsetDateTime now = OffsetDateTime.now();
        List<ForumBookmark> due = bookmarkMapper.selectList(new LambdaQueryWrapper<ForumBookmark>()
                .isNotNull(ForumBookmark::getRemindAt)
                .isNull(ForumBookmark::getRemindedAt)
                .le(ForumBookmark::getRemindAt, now)
                .last("LIMIT 100"));
        for (ForumBookmark b : due) {
            if (notificationService != null) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("topicId", b.getTopicId());
                payload.put("postId", b.getPostId());
                payload.put("note", b.getNote());
                notificationService.notifyUser(b.getUserId(), null, "FORUM_BOOKMARK_REMINDER",
                        "FORUM_TOPIC", b.getTopicId(), payload);
            }
            b.setRemindedAt(now);
            bookmarkMapper.updateById(b);
        }
    }

    @Transactional
    public ForumDraft saveDraft(Long userId, String draftKey, Long boardId, Long topicId,
                                String title, String prefix, String contentMd) {
        return saveDraft(userId, draftKey, boardId, topicId, title, prefix,
                ForumRichTextSanitizer.FORMAT_MARKDOWN, contentMd);
    }

    @Transactional
    public ForumDraft saveDraft(Long userId, String draftKey, Long boardId, Long topicId,
                                String title, String prefix, String contentFormat, String contentMd) {
        String normFormat = ForumRichTextSanitizer.normalizeFormat(contentFormat);
        String key = (draftKey == null || draftKey.isBlank()) ? "default" : draftKey.trim();
        ForumDraft existing = draftMapper.selectOne(new LambdaQueryWrapper<ForumDraft>()
                .eq(ForumDraft::getUserId, userId)
                .eq(ForumDraft::getDraftKey, key));
        OffsetDateTime now = OffsetDateTime.now();
        if (existing != null) {
            existing.setBoardId(boardId);
            existing.setTopicId(topicId);
            existing.setTitle(title == null ? "" : title.trim());
            existing.setPrefix(prefix == null ? "" : prefix.trim());
            existing.setContentFormat(normFormat);
            existing.setContentMd(contentMd == null ? "" : contentMd);
            existing.setUpdatedAt(now);
            draftMapper.updateById(existing);
            return existing;
        }
        int maxDrafts = configService.getInt("forum.drafts.max_per_user");
        Long count = draftMapper.selectCount(new LambdaQueryWrapper<ForumDraft>()
                .eq(ForumDraft::getUserId, userId));
        if (count != null && count >= maxDrafts) {
            throw new BusinessException(ErrorCode.CONFLICT, "Maximum forum drafts reached");
        }
        ForumDraft d = new ForumDraft();
        d.setUserId(userId);
        d.setDraftKey(key);
        d.setBoardId(boardId);
        d.setTopicId(topicId);
        d.setTitle(title == null ? "" : title.trim());
        d.setPrefix(prefix == null ? "" : prefix.trim());
        d.setContentFormat(normFormat);
        d.setContentMd(contentMd == null ? "" : contentMd);
        d.setUpdatedAt(now);
        draftMapper.insert(d);
        return d;
    }

    public List<ForumDraft> listDrafts(Long userId) {
        return draftMapper.selectList(new LambdaQueryWrapper<ForumDraft>()
                .eq(ForumDraft::getUserId, userId)
                .orderByDesc(ForumDraft::getUpdatedAt));
    }

    @Transactional
    public void deleteDraft(Long userId, String draftKey) {
        draftMapper.delete(new LambdaQueryWrapper<ForumDraft>()
                .eq(ForumDraft::getUserId, userId)
                .eq(ForumDraft::getDraftKey, draftKey));
    }

    @Transactional
    public Map<String, Object> votePoll(Long pollId, Long userId, List<Integer> optionIndices) {
        ForumPoll poll = pollMapper.selectById(pollId);
        if (poll == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Poll not found");
        }
        if (poll.getClosesAt() != null && poll.getClosesAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Poll has closed");
        }
        List<String> options = parseOptions(poll.getOptionsJson());
        List<Integer> distinct = optionIndices == null ? List.of() : optionIndices.stream().distinct().toList();
        if (distinct.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Select at least one option");
        }
        if (!Boolean.TRUE.equals(poll.getMultipleChoice()) && distinct.size() > 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Only one option allowed for this poll");
        }
        for (Integer idx : distinct) {
            if (idx == null || idx < 0 || idx >= options.size()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid option index");
            }
        }
        pollVoteMapper.delete(new LambdaQueryWrapper<ForumPollVote>()
                .eq(ForumPollVote::getPollId, pollId)
                .eq(ForumPollVote::getUserId, userId));
        OffsetDateTime now = OffsetDateTime.now();
        for (Integer idx : distinct) {
            ForumPollVote v = new ForumPollVote();
            v.setPollId(pollId);
            v.setUserId(userId);
            v.setOptionIndex(idx);
            v.setCreatedAt(now);
            pollVoteMapper.insert(v);
        }
        return getPollResults(pollId);
    }

    public Map<String, Object> getPollResults(Long pollId) {
        ForumPoll poll = pollMapper.selectById(pollId);
        if (poll == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Poll not found");
        }
        List<String> options = parseOptions(poll.getOptionsJson());
        List<ForumPollVote> votes = pollVoteMapper.selectList(new LambdaQueryWrapper<ForumPollVote>()
                .eq(ForumPollVote::getPollId, pollId));
        List<Map<String, Object>> breakdown = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            int idx = i;
            long count = votes.stream().filter(v -> v.getOptionIndex() != null && v.getOptionIndex() == idx).count();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", i);
            item.put("label", options.get(i));
            item.put("votes", count);
            breakdown.add(item);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("pollId", pollId);
        res.put("question", poll.getQuestion());
        res.put("multipleChoice", poll.getMultipleChoice());
        res.put("closesAt", poll.getClosesAt());
        res.put("totalVotes", votes.size());
        res.put("options", breakdown);
        return res;
    }

    private List<String> parseOptions(String json) {
        try {
            return jsonMapper.readValue(json == null ? "[]" : json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
