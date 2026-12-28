package com.fuzstar.backend.community.controller;

import com.fuzstar.backend.community.service.RssFeedService;
import com.fuzstar.backend.gallery.model.Artwork;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/rss")
@Tag(name = "Read-Only RSS Feeds")
public class RssFeedController {

    private final RssFeedService rssFeedService;

    public RssFeedController(RssFeedService rssFeedService) {
        this.rssFeedService = rssFeedService;
    }

    @GetMapping(value = "/artworks", produces = "application/rss+xml;charset=UTF-8")
    @Operation(summary = "RSS 2.0 feed of latest public approved artworks")
    public String artworksFeed(@RequestParam(defaultValue = "20") int limit) {
        return rssFeedService.artworksFeed(limit);
    }

    @GetMapping(value = "/users/{username}", produces = "application/rss+xml;charset=UTF-8")
    @Operation(summary = "RSS 2.0 feed for a creator's public artworks")
    public String userFeed(@PathVariable String username, @RequestParam(defaultValue = "20") int limit) {
        return rssFeedService.userFeed(username, limit);
    }

    public String renderRss(String title, String description, List<Artwork> items) {
        return rssFeedService.renderRss(title, description, items);
    }

    public static String xmlEscape(String s) {
        return RssFeedService.xmlEscape(s);
    }
}
