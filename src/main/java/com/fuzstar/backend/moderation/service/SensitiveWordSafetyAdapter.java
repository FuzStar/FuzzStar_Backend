package com.fuzstar.backend.moderation.service;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.github.houbb.sensitive.word.core.SensitiveWordHelper;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Mature library-based content safety adapter using houbb/sensitive-word (DFA) and jsoup XSS sanitizer.
 */
@Service
public class SensitiveWordSafetyAdapter implements ContentSafetyGateway {

    private final DynamicConfigService configService;

    public SensitiveWordSafetyAdapter(DynamicConfigService configService) {
        this.configService = configService;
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
