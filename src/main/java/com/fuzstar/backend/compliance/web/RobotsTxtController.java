package com.fuzstar.backend.compliance.web;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Dynamic robots.txt controlled by system_configs to block AI training crawlers.
 */
@RestController
public class RobotsTxtController {

    private final DynamicConfigService configService;

    public RobotsTxtController(DynamicConfigService configService) {
        this.configService = configService;
    }

    @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public String robotsTxt() {
        StringBuilder sb = new StringBuilder();
        if (configService.getBoolean("compliance.robots.disallow_ai_bots")) {
            List<String> bots = configService.getCsvList("compliance.robots.ai_bot_agents");
            for (String bot : bots) {
                String trimmed = bot == null ? "" : bot.trim();
                if (!trimmed.isEmpty()) {
                    sb.append("User-agent: ").append(trimmed).append('\n');
                    sb.append("Disallow: /\n\n");
                }
            }
        }
        sb.append("User-agent: *\n");
        sb.append("Disallow: /api/v1/community/map/\n");
        sb.append("Allow: /\n");
        return sb.toString();
    }
}
