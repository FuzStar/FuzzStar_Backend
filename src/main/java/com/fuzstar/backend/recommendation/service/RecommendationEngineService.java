package com.fuzstar.backend.recommendation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.recommendation.mapper.UserInterestSignalMapper;
import com.fuzstar.backend.recommendation.model.UserInterestSignal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class RecommendationEngineService {

    private static final Logger log = LoggerFactory.getLogger(RecommendationEngineService.class);
    private static final Set<String> VALID_SIGNAL_TYPES = Set.of("TAG", "SPECIES", "CREATOR", "TOPIC");

    private final UserInterestSignalMapper signalMapper;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;

    public RecommendationEngineService(UserInterestSignalMapper signalMapper,
                                       DynamicConfigService configService,
                                       JsonMapper jsonMapper) {
        this.signalMapper = signalMapper;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public Map<String, Object> capabilities() {
        return Map.of(
                "strategy", resolveStrategy(null, false),
                "allowUserOptOut", configService.getBoolean("feed.recommendation.allow_user_opt_out", true),
                "abPersonalizedPercent", configService.getInt("feed.recommendation.ab_personalized_percent", 100),
                "maxPerAuthorInPage", configService.getInt("feed.recommendation.diversity.max_per_author_in_page", 2),
                "coldStartBoostHours", configService.getInt("feed.recommendation.cold_start.boost_hours", 12)
        );
    }

    public String resolveStrategy(Long userId, boolean userOptOut) {
        boolean allowOptOut = configService.getBoolean("feed.recommendation.allow_user_opt_out", true);
        if (allowOptOut && userOptOut) {
            return "CHRONOLOGICAL";
        }
        String configured = configService.getString("feed.recommendation.strategy", "PERSONALIZED_SCORE")
                .trim().toUpperCase(Locale.ROOT);
        if ("PERSONALIZED_SCORE".equals(configured) && userId != null) {
            int pct = Math.max(0, Math.min(100, configService.getInt("feed.recommendation.ab_personalized_percent", 100)));
            long bucket = Math.abs(userId % 100);
            if (bucket >= pct) {
                return "CHRONOLOGICAL";
            }
        }
        return configured;
    }

    @Transactional
    public UserInterestSignal recordSignal(Long userId, String rawType, String targetKey, double weightDelta) {
        String type = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_SIGNAL_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid signalType: " + type);
        }
        String key = targetKey == null ? "" : targetKey.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetKey is required");
        }
        OffsetDateTime now = OffsetDateTime.now();
        UserInterestSignal existing = signalMapper.selectOne(new LambdaQueryWrapper<UserInterestSignal>()
                .eq(UserInterestSignal::getUserId, userId)
                .eq(UserInterestSignal::getSignalType, type)
                .eq(UserInterestSignal::getTargetKey, key));
        if (existing != null) {
            existing.setWeight(Math.max(0.0, Math.min(100.0, existing.getWeight() + weightDelta)));
            existing.setUpdatedAt(now);
            signalMapper.updateById(existing);
            return existing;
        }
        UserInterestSignal sig = new UserInterestSignal();
        sig.setUserId(userId);
        sig.setSignalType(type);
        sig.setTargetKey(key);
        sig.setWeight(Math.max(0.1, Math.min(100.0, weightDelta)));
        sig.setUpdatedAt(now);
        signalMapper.insert(sig);
        return sig;
    }

    public List<UserInterestSignal> listSignals(Long userId) {
        return signalMapper.selectList(new LambdaQueryWrapper<UserInterestSignal>()
                .eq(UserInterestSignal::getUserId, userId)
                .orderByDesc(UserInterestSignal::getWeight));
    }

    public List<ScoredCandidate> rankCandidates(Long userId, boolean optOut, List<CandidateItem> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        String strategy = resolveStrategy(userId, optOut);
        if ("CHRONOLOGICAL".equals(strategy) || "EXTERNAL_SERVICE".equals(strategy)) {
            return candidates.stream()
                    .sorted(Comparator.comparing(CandidateItem::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .map(c -> new ScoredCandidate(c.itemId(), c.authorId(), 0.0, strategy, List.of("chronological")))
                    .toList();
        }
        double wLike = 2.0, wComment = 3.0, wBookmark = 2.5, wTag = 5.0, gravity = 1.5;
        try {
            JsonNode w = jsonMapper.readTree(configService.getString("feed.recommendation.weights_json", "{}"));
            wLike = w.path("like").asDouble(wLike);
            wComment = w.path("comment").asDouble(wComment);
            wBookmark = w.path("bookmark").asDouble(wBookmark);
            wTag = w.path("tagMatch").asDouble(wTag);
            gravity = Math.max(0.1, w.path("decayGravity").asDouble(gravity));
        } catch (Exception e) {
            log.warn("Failed to parse feed.recommendation.weights_json; using defaults: {}", e.getMessage());
        }

        Map<String, Double> tagWeights = new HashMap<>();
        if ("PERSONALIZED_SCORE".equals(strategy) && userId != null) {
            for (UserInterestSignal s : listSignals(userId)) {
                if ("TAG".equals(s.getSignalType())) {
                    tagWeights.put(s.getTargetKey(), s.getWeight());
                }
            }
        }
        int coldHours = Math.max(0, configService.getInt("feed.recommendation.cold_start.boost_hours", 12));
        int maxPerAuthor = Math.max(1, configService.getInt("feed.recommendation.diversity.max_per_author_in_page", 2));
        OffsetDateTime now = OffsetDateTime.now();

        List<ScoredCandidate> scored = new ArrayList<>();
        for (CandidateItem c : candidates) {
            List<String> reasons = new ArrayList<>();
            double raw = c.likeCount() * wLike + c.commentCount() * wComment + c.bookmarkCount() * wBookmark;
            if (raw > 0) {
                reasons.add("recent_engagement");
            }
            if (!tagWeights.isEmpty() && c.tags() != null) {
                for (String t : c.tags()) {
                    if (t != null) {
                        Double tw = tagWeights.get(t.trim().toLowerCase(Locale.ROOT));
                        if (tw != null && tw > 0) {
                            raw += tw * wTag;
                            reasons.add("tag:" + t.trim());
                        }
                    }
                }
            }
            long ageHours = c.createdAt() == null ? 24 : Math.max(0, Duration.between(c.createdAt(), now).toHours());
            if (coldHours > 0 && ageHours <= coldHours) {
                raw += 3.0;
                reasons.add("cold_start_boost");
            }
            double score = raw / Math.pow(ageHours + 2.0, gravity);
            scored.add(new ScoredCandidate(c.itemId(), c.authorId(), score, strategy, reasons));
        }
        scored.sort(Comparator.comparingDouble(ScoredCandidate::score).reversed());

        // Author diversity scatter
        List<ScoredCandidate> diversified = new ArrayList<>();
        Map<Long, Integer> authorCounts = new HashMap<>();
        for (ScoredCandidate sc : scored) {
            int cnt = authorCounts.getOrDefault(sc.authorId(), 0);
            if (cnt < maxPerAuthor) {
                diversified.add(sc);
                authorCounts.put(sc.authorId(), cnt + 1);
            }
        }
        return diversified;
    }

    public record CandidateItem(
            Long itemId,
            Long authorId,
            int likeCount,
            int commentCount,
            int bookmarkCount,
            List<String> tags,
            OffsetDateTime createdAt
    ) {}

    public record ScoredCandidate(
            Long itemId,
            Long authorId,
            double score,
            String strategy,
            List<String> scoreReasons
    ) {}
}
