package com.fuzstar.backend.community.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.time.format.DateTimeFormatter;
import java.util.List;

@RestController
@RequestMapping("/api/v1/rss")
@Tag(name = "Read-Only RSS Feeds")
public class RssFeedController {

    private final ArtworkMapper artworkMapper;
    private final UserMapper userMapper;
    private final DynamicConfigService configService;
    private final SecurityProperties securityProperties;

    public RssFeedController(ArtworkMapper artworkMapper,
                             UserMapper userMapper,
                             DynamicConfigService configService,
                             SecurityProperties securityProperties) {
        this.artworkMapper = artworkMapper;
        this.userMapper = userMapper;
        this.configService = configService;
        this.securityProperties = securityProperties;
    }

    @GetMapping(value = "/artworks", produces = "application/rss+xml;charset=UTF-8")
    @Operation(summary = "RSS 2.0 feed of latest public approved artworks")
    public String artworksFeed(@RequestParam(defaultValue = "20") int limit) {
        assertEnabled();
        int safe = Math.max(1, Math.min(50, limit));
        List<Artwork> items = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getId)
                .last("LIMIT " + safe));
        return renderRss("FuzzStar Latest Artworks", "Chronological public artworks (No-AI, SFW)", items);
    }

    @GetMapping(value = "/users/{username}", produces = "application/rss+xml;charset=UTF-8")
    @Operation(summary = "RSS 2.0 feed for a creator's public artworks")
    public String userFeed(@PathVariable String username, @RequestParam(defaultValue = "20") int limit) {
        assertEnabled();
        User u = userMapper.findByUsernameActive(username);
        if (u == null || "DELETED".equals(u.getStatus()) || "PENDING_DELETION".equals(u.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        int safe = Math.max(1, Math.min(50, limit));
        List<Artwork> items = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getAuthorUserId, u.getId())
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getId)
                .last("LIMIT " + safe));
        return renderRss("FuzzStar - " + u.getNickname(), "Public artworks by @" + u.getUsername(), items);
    }

    private void assertEnabled() {
        if (!configService.getBoolean("feature.rss.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "RSS feeds are currently disabled");
        }
    }

    public String renderRss(String title, String description, List<Artwork> items) {
        String base = securityProperties.getPublicUrl();
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<rss version=\"2.0\"><channel>\n");
        sb.append("<title>").append(xmlEscape(title)).append("</title>\n");
        sb.append("<link>").append(xmlEscape(base)).append("</link>\n");
        sb.append("<description>").append(xmlEscape(description)).append("</description>\n");
        for (Artwork a : items) {
            sb.append("<item>\n");
            sb.append("<title>").append(xmlEscape(a.getTitle())).append("</title>\n");
            sb.append("<link>").append(xmlEscape(base + "/artworks/" + a.getId())).append("</link>\n");
            sb.append("<guid isPermaLink=\"false\">artwork-").append(a.getId()).append("</guid>\n");
            sb.append("<description>").append(xmlEscape(a.getDescription())).append("</description>\n");
            if (a.getPublishedAt() != null) {
                sb.append("<pubDate>").append(DateTimeFormatter.RFC_1123_DATE_TIME.format(a.getPublishedAt())).append("</pubDate>\n");
            }
            sb.append("</item>\n");
        }
        sb.append("</channel></rss>");
        return sb.toString();
    }

    public static String xmlEscape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
