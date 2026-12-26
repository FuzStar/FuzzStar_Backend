package com.fuzstar.backend.platform.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.service.CommunityCurationService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Share Cards - oEmbed & OpenGraph")
public class OEmbedShareController {

    private final ArtworkMapper artworkMapper;
    private final FursonaMapper fursonaMapper;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private CommunityCurationService curationService;
    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private UserPrivacySettingMapper privacyMapper;

    public OEmbedShareController(ArtworkMapper artworkMapper,
                                 FursonaMapper fursonaMapper,
                                 DynamicConfigService configService) {
        this.artworkMapper = artworkMapper;
        this.fursonaMapper = fursonaMapper;
        this.configService = configService;
    }

    @GetMapping("/oembed")
    @Operation(summary = "Return oEmbed metadata for QQ/Discord/Telegram/Bluesky link previews")
    public Map<String, Object> oembed(@RequestParam String type, @RequestParam Long id) {
        if (!configService.getBoolean("share.oembed.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "oEmbed sharing is disabled");
        }
        Map<String, Object> og = buildOg(type, id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("version", "1.0");
        out.put("type", "link");
        out.put("provider_name", "FuzzStar");
        out.put("title", og.get("title"));
        out.put("description", og.get("description"));
        out.put("cw_masked", og.get("cwMasked"));
        return out;
    }

    @GetMapping("/share/og/{type}/{id}")
    public ApiResponse<Map<String, Object>> og(@PathVariable String type, @PathVariable Long id) {
        return ApiResponse.ok(buildOg(type, id));
    }

    private Map<String, Object> buildOg(String type, Long id) {
        Map<String, Object> out = new LinkedHashMap<>();
        if ("artwork".equalsIgnoreCase(type)) {
            Artwork a = artworkMapper.selectById(id);
            if (a == null || a.getDeletedAt() != null
                    || !"PUBLIC".equalsIgnoreCase(a.getVisibility())
                    || !"PUBLISHED".equalsIgnoreCase(a.getPublishStatus())
                    || !"APPROVED".equalsIgnoreCase(a.getModerationStatus())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Public artwork not found");
            }
            List<String> cws = curationService == null ? List.of() : curationService.getArtworkWarnings(id);
            boolean masked = !cws.isEmpty();
            out.put("title", masked ? "[Content Warning] " + a.getTitle() : a.getTitle());
            out.put("description", masked ? "Contains content warnings: " + String.join(", ", cws) : (a.getDescription() == null ? "" : a.getDescription()));
            out.put("cwMasked", masked);
            out.put("type", "artwork");
            return out;
        }
        if ("fursona".equalsIgnoreCase(type)) {
            Fursona f = fursonaMapper.selectById(id);
            if (f == null || f.getDeletedAt() != null || !"PUBLIC".equalsIgnoreCase(f.getVisibility())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
            }
            if (userMapper != null) {
                User owner = userMapper.selectById(f.getOwnerUserId());
                if (owner == null || owner.getDeletedAt() != null
                        || "DELETED".equals(owner.getStatus()) || "PENDING_DELETION".equals(owner.getStatus())) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
                }
                String profileVisibility = "PUBLIC";
                if (privacyMapper != null) {
                    UserPrivacySetting privacy = privacyMapper.selectById(owner.getId());
                    if (privacy != null && privacy.getProfileVisibility() != null) {
                        profileVisibility = privacy.getProfileVisibility();
                    }
                }
                if (!"PUBLIC".equalsIgnoreCase(profileVisibility)) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
                }
            }
            out.put("title", f.getName());
            out.put("description", f.getSpecies() == null ? "" : f.getSpecies());
            out.put("cwMasked", false);
            out.put("type", "fursona");
            return out;
        }
        throw new BusinessException(ErrorCode.BAD_REQUEST, "Unsupported share type: " + type);
    }
}
