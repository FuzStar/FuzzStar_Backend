package com.fuzstar.backend.risk.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.risk.mapper.RiskEntityListMapper;
import com.fuzstar.backend.risk.mapper.RiskEventMapper;
import com.fuzstar.backend.risk.mapper.RiskRuleMapper;
import com.fuzstar.backend.risk.model.RiskEntityList;
import com.fuzstar.backend.risk.model.RiskEvent;
import com.fuzstar.backend.risk.model.RiskRule;
import com.fuzstar.backend.security.tencent.Tc3Signer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class RiskEngineService {

    private static final Logger log = LoggerFactory.getLogger(RiskEngineService.class);
    private static final String FREQ_PREFIX = "risk:freq:";

    private final RiskRuleMapper ruleMapper;
    private final RiskEventMapper eventMapper;
    private final RiskEntityListMapper entityListMapper;
    private final DynamicConfigService configService;
    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;

    public RiskEngineService(RiskRuleMapper ruleMapper,
                             RiskEventMapper eventMapper,
                             RiskEntityListMapper entityListMapper,
                             DynamicConfigService configService,
                             StringRedisTemplate redisTemplate,
                             JsonMapper jsonMapper) {
        this.ruleMapper = ruleMapper;
        this.eventMapper = eventMapper;
        this.entityListMapper = entityListMapper;
        this.configService = configService;
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
    }

    public RiskDecision evaluate(RiskContext ctx) {
        String mode = configService.getString("risk.engine.mode", "ENFORCE").trim().toUpperCase(Locale.ROOT);
        if ("DISABLED".equals(mode)) {
            return new RiskDecision(0, "ALLOW", mode, List.of());
        }
        if (ctx.isAdmin() && configService.getBoolean("risk.whitelist.bypass_admin", true)) {
            return new RiskDecision(0, "ALLOW", mode, List.of("admin_bypass"));
        }
        String scene = ctx.scene() == null ? "ALL" : ctx.scene().trim().toUpperCase(Locale.ROOT);
        String ipHash = (ctx.ip() == null || ctx.ip().isBlank()) ? "" : Tc3Signer.sha256Hex(ctx.ip().trim());
        int totalScore = 0;
        List<String> hitRules = new ArrayList<>();

        // 1. Entity list check
        if (ctx.userId() != null) {
            if (existsInList("WHITE", "USER", String.valueOf(ctx.userId()))) {
                return new RiskDecision(0, "ALLOW", mode, List.of("user_whitelist"));
            }
            if (existsInList("BLACK", "USER", String.valueOf(ctx.userId()))) {
                totalScore += 100;
                hitRules.add("USER_BLACKLIST");
            }
        }
        if (!ipHash.isEmpty() && existsInList("BLACK", "IP_CIDR", ctx.ip().trim())) {
            totalScore += 95;
            hitRules.add("IP_BLACKLIST");
        }

        // 2. Sliding window counter
        String subject = ctx.userId() != null ? "u:" + ctx.userId() : ("ip:" + ipHash);
        String freqKey = FREQ_PREFIX + scene + ":" + subject;
        Long count = redisTemplate.opsForValue().increment(freqKey);
        if (count != null && count == 1L) {
            redisTemplate.expire(freqKey, Duration.ofMinutes(1));
        }
        long currentFreq = count == null ? 0L : count;

        // 3. Configurable rules
        List<RiskRule> rules = ruleMapper.selectList(new LambdaQueryWrapper<RiskRule>()
                .eq(RiskRule::getEnabled, true)
                .and(w -> w.eq(RiskRule::getScene, scene).or().eq(RiskRule::getScene, "ALL"))
                .orderByAsc(RiskRule::getPriority));
        for (RiskRule rule : rules) {
            try {
                JsonNode cond = jsonMapper.readTree(rule.getConditionExprJson() == null ? "{}" : rule.getConditionExprJson());
                if (cond.has("maxFrequencyPerMin")) {
                    int maxFreq = cond.path("maxFrequencyPerMin").asInt(Integer.MAX_VALUE);
                    if (currentFreq > maxFreq) {
                        totalScore += rule.getScoreDelta();
                        hitRules.add(rule.getRuleCode());
                    }
                }
            } catch (Exception e) {
                log.warn("Failed to parse risk rule conditionExprJson for ruleCode={}: {}",
                        rule.getRuleCode(), e.getMessage());
            }
        }

        String decision = resolveDecision(totalScore);
        recordEvent(ctx, scene, ipHash, totalScore, hitRules, decision, mode);
        String effective = "SHADOW".equals(mode) ? "ALLOW" : decision;
        return new RiskDecision(totalScore, effective, mode, hitRules);
    }

    public RiskDecision enforceOrThrow(RiskContext ctx) {
        RiskDecision d = evaluate(ctx);
        if ("BLOCK".equals(d.decision())) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Action blocked by risk engine (score=" + d.score() + ")");
        }
        if ("CHALLENGE".equals(d.decision())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Captcha or step-up challenge required (score=" + d.score() + ")");
        }
        return d;
    }

    private String resolveDecision(int score) {
        if (score >= configService.getInt("risk.thresholds.block", 90)) return "BLOCK";
        if (score >= configService.getInt("risk.thresholds.review", 75)) return "REVIEW";
        if (score >= configService.getInt("risk.thresholds.shadow_limit", 60)) return "SHADOW_LIMIT";
        if (score >= configService.getInt("risk.thresholds.challenge", 40)) return "CHALLENGE";
        return "ALLOW";
    }

    private boolean existsInList(String listType, String entityType, String value) {
        OffsetDateTime now = OffsetDateTime.now();
        return entityListMapper.selectCount(new LambdaQueryWrapper<RiskEntityList>()
                .eq(RiskEntityList::getListType, listType)
                .eq(RiskEntityList::getEntityType, entityType)
                .eq(RiskEntityList::getEntityValue, value)
                .and(w -> w.isNull(RiskEntityList::getExpiresAt).or().gt(RiskEntityList::getExpiresAt, now))) > 0;
    }

    private void recordEvent(RiskContext ctx, String scene, String ipHash, int score,
                             List<String> hitRules, String decision, String mode) {
        if (score <= 0 && "ALLOW".equals(decision)) {
            return;
        }
        RiskEvent ev = new RiskEvent();
        ev.setUserId(ctx.userId());
        ev.setScene(scene);
        ev.setTargetType(ctx.targetType() == null ? "" : ctx.targetType());
        ev.setTargetId(ctx.targetId() == null ? "" : ctx.targetId());
        ev.setIpHash(ipHash);
        ev.setDeviceFp(ctx.deviceFp() == null ? "" : ctx.deviceFp());
        ev.setTotalScore(score);
        ev.setHitRulesJson(jsonMapper.writeValueAsString(hitRules));
        ev.setDecision(decision);
        ev.setMode(mode);
        ev.setCreatedAt(OffsetDateTime.now());
        eventMapper.insert(ev);
    }

    public List<RiskRule> listRules() {
        return ruleMapper.selectList(new LambdaQueryWrapper<RiskRule>().orderByAsc(RiskRule::getPriority));
    }

    @Transactional
    public RiskRule saveRule(Long id, String ruleCode, String scene, String conditionExprJson,
                             Integer scoreDelta, String actionHint, Integer priority, Boolean enabled, String description) {
        OffsetDateTime now = OffsetDateTime.now();
        RiskRule rule = id != null ? ruleMapper.selectById(id) : null;
        boolean isNew = (rule == null);
        if (isNew) {
            rule = new RiskRule();
            rule.setCreatedAt(now);
        }
        rule.setRuleCode(ruleCode.trim().toUpperCase(Locale.ROOT));
        rule.setScene((scene == null || scene.isBlank()) ? "ALL" : scene.trim().toUpperCase(Locale.ROOT));
        rule.setConditionExprJson((conditionExprJson == null || conditionExprJson.isBlank()) ? "{}" : conditionExprJson.trim());
        rule.setScoreDelta(scoreDelta == null ? 0 : scoreDelta);
        rule.setActionHint((actionHint == null || actionHint.isBlank()) ? "ALLOW" : actionHint.trim().toUpperCase(Locale.ROOT));
        rule.setPriority(priority == null ? 100 : priority);
        rule.setEnabled(enabled == null || enabled);
        rule.setDescription(description == null ? "" : description.trim());
        rule.setUpdatedAt(now);
        if (isNew) {
            ruleMapper.insert(rule);
        } else {
            ruleMapper.updateById(rule);
        }
        return rule;
    }

    public List<RiskEvent> recentEvents(int limit) {
        int safe = Math.max(1, Math.min(200, limit));
        return eventMapper.selectList(new LambdaQueryWrapper<RiskEvent>()
                .orderByDesc(RiskEvent::getCreatedAt)
                .last("LIMIT " + safe));
    }

    @Transactional
    public RiskEntityList addEntity(String listType, String entityType, String entityValue,
                                    String reason, OffsetDateTime expiresAt) {
        String normList = listType.trim().toUpperCase(Locale.ROOT);
        if (!List.of("WHITE", "BLACK", "GRAY").contains(normList)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid listType: " + normList);
        }
        String normEntity = entityType.trim().toUpperCase(Locale.ROOT);
        if (!List.of("USER", "IP_CIDR", "DEVICE_FP", "DOMAIN").contains(normEntity)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid entityType: " + normEntity);
        }
        RiskEntityList item = new RiskEntityList();
        item.setListType(normList);
        item.setEntityType(normEntity);
        item.setEntityValue(entityValue.trim());
        item.setReason(reason == null ? "" : reason.trim());
        item.setExpiresAt(expiresAt);
        item.setCreatedAt(OffsetDateTime.now());
        entityListMapper.insert(item);
        return item;
    }

    public record RiskContext(Long userId, boolean isAdmin, String scene, String ip,
                              String deviceFp, String targetType, String targetId) {}

    public record RiskDecision(int score, String decision, String mode, List<String> hitRules) {}
}
