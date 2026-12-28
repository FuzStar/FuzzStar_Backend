package com.fuzstar.backend.platform.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.platform.service.OEmbedShareService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Share Cards - oEmbed & OpenGraph")
public class OEmbedShareController {

    private final OEmbedShareService oEmbedShareService;

    public OEmbedShareController(OEmbedShareService oEmbedShareService) {
        this.oEmbedShareService = oEmbedShareService;
    }

    @GetMapping("/oembed")
    @Operation(summary = "Return oEmbed metadata for QQ/Discord/Telegram/Bluesky link previews")
    public Map<String, Object> oembed(@RequestParam String type, @RequestParam Long id) {
        return oEmbedShareService.oembed(type, id);
    }

    @GetMapping("/share/og/{type}/{id}")
    public ApiResponse<Map<String, Object>> og(@PathVariable String type, @PathVariable Long id) {
        return ApiResponse.ok(oEmbedShareService.buildOg(type, id));
    }
}
