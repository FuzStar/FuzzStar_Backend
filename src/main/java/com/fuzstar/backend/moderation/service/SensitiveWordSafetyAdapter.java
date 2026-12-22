package com.fuzstar.backend.moderation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.SensitiveWord;
import com.github.houbb.sensitive.word.core.SensitiveWordHelper;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * Mature library-based content safety adapter using houbb/sensitive-word (DFA),
 * jsoup XSS sanitizer, and dynamically managed DB sensitive words.
 */
@Service
public class SensitiveWordSafetyAdapter implements ContentSafetyGateway {

    private final DynamicConfigService configService;
    private final SensitiveWordMapper sensitiveWordMapper;
    private volatile List<SensitiveWord> cachedCustomWords = List.of();
    private volatile boolean customWordsLoaded = false;

    public SensitiveWordSafetyAdapter(DynamicConfigService configService) {
        this(configService, null);
    }

    @Autowired
    public SensitiveWordSafetyAdapter(DynamicConfigService configService, SensitiveWordMapper sensitiveWordMapper) {
        this.configService = configService;
        this.sensitiveWordMapper = sensitiveWordMapper;
    }

    public synchronized void reloadCustomWords() {
        if (sensitiveWordMapper == null) {
            cachedCustomWords = List.of();
            customWordsLoaded = true;
            return;
        }
        List<SensitiveWord> rows = sensitiveWordMapper.selectList(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getEnabled, true));
        cachedCustomWords = rows == null ? List.of() : List.copyOf(rows);
        customWordsLoaded = true;
    }

    public String sanitizePlainText(String input) {
        if (input == null) {
            return "";
        }
        return Jsoup.clean(input, Safelist.none());
    }

    public String sanitizeMarkdownText(String input) {
        if (input == null) {
            return "";
        }
        return Jsoup.clean(input, Safelist.basic());
    }

    @Override
    public SafetyCheckResult checkText(String text) {
        if (text == null || text.isBlank()) {
            return SafetyCheckResult.pass();
        }
        if (!configService.getBoolean("moderation.sensitive_word.enabled")) {
            return SafetyCheckResult.pass();
        }

        // Check dynamically configured DB words first (supports BLOCK / REVIEW per word)
        if (!customWordsLoaded && sensitiveWordMapper != null) {
            reloadCustomWords();
        }
        String lowerText = text.toLowerCase(Locale.ROOT);
        for (SensitiveWord sw : cachedCustomWords) {
            if (sw.getWord() != null && !sw.getWord().isBlank()
                    && lowerText.contains(sw.getWord().toLowerCase(Locale.ROOT))) {
                String reason = "Custom rule hit [" + sw.getCategory() + "]: " + sw.getWord();
                return "REVIEW".equalsIgnoreCase(sw.getAction())
                        ? SafetyCheckResult.review(reason)
                        : SafetyCheckResult.block(reason);
            }
        }

        // Check built-in DFA dictionary
        List<String> hits = SensitiveWordHelper.findAll(text);
        if (hits == null || hits.isEmpty()) {
            return SafetyCheckResult.pass();
        }
        String reason = "Sensitive word detected: " + String.join(",", hits.stream().limit(3).toList());
        return configService.getBoolean("moderation.sensitive_word.block_on_hit")
                ? SafetyCheckResult.block(reason)
                : SafetyCheckResult.review(reason);
    }
}
