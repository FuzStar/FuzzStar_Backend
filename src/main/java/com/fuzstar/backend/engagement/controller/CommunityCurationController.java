package com.fuzstar.backend.engagement.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.engagement.service.CommunityCurationService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/engagement/curation")
@Tag(name = "Engagement - Guestbook, Collections, Social Cards & CW")
public class CommunityCurationController {

    private final CommunityCurationService service;

    public CommunityCurationController(CommunityCurationService service) {
        this.service = service;
    }

    @PostMapping("/guestbook")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Post a message on a user or fursona public guestbook")
    public ApiResponse<GuestbookEntry> postGuestbook(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @Valid @RequestBody GuestbookRequest req) {
        return ApiResponse.ok(service.postGuestbook(req.targetType(), req.targetId(), principal.userId(), req.content()));
    }

    @GetMapping("/guestbook")
    public ApiResponse<List<GuestbookEntry>> listGuestbook(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @RequestParam String targetType,
                                                           @RequestParam Long targetId) {
        return ApiResponse.ok(service.listGuestbook(
                targetType, targetId,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @DeleteMapping("/guestbook/{id}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Void> deleteGuestbook(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        service.deleteGuestbook(id, principal.userId(), principal.role());
        return ApiResponse.ok();
    }

    @PostMapping("/collections")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a cross-author curated collection")
    public ApiResponse<CuratedCollection> createCollection(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @Valid @RequestBody CollectionRequest req) {
        return ApiResponse.ok(service.createCollection(principal.userId(), req.title(), req.description(), req.visibility()));
    }

    @PostMapping("/collections/{collectionId}/items")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<CuratedCollectionItem> addItem(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long collectionId,
                                                      @Valid @RequestBody CollectionItemRequest req) {
        return ApiResponse.ok(service.addItemToCollection(
                collectionId, principal.userId(), req.artworkId(), req.curatorNote(), req.sortOrder()));
    }

    @GetMapping("/collections")
    public ApiResponse<List<CuratedCollection>> listCollections() {
        return ApiResponse.ok(service.listPublicCollections());
    }

    @GetMapping("/collections/{collectionId}/items")
    public ApiResponse<List<CuratedCollectionItem>> listItems(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @PathVariable Long collectionId) {
        return ApiResponse.ok(service.listCollectionItems(
                collectionId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/social-cards")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Publish an expiring social card to the exchange plaza")
    public ApiResponse<SocialCard> publishCard(@AuthenticationPrincipal AuthPrincipal principal,
                                               @Valid @RequestBody SocialCardRequest req) {
        return ApiResponse.ok(service.publishSocialCard(
                principal.userId(), req.headline(), req.region(), req.speciesTags(), req.interestTags(),
                req.frequentConventions(), req.externalContactHint(),
                req.mutualOnlyContact() == null || req.mutualOnlyContact(),
                req.ttlDays() == null ? 14 : req.ttlDays()));
    }

    @GetMapping("/social-cards")
    public ApiResponse<List<SocialCard>> listCards(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.listActiveSocialCards(principal == null ? null : principal.userId()));
    }

    @PutMapping("/artworks/{artworkId}/cw")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Set content warning / spoiler tags on an artwork")
    public ApiResponse<List<String>> setWarnings(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long artworkId,
                                                 @RequestBody List<String> tags) {
        return ApiResponse.ok(service.setArtworkWarnings(
                artworkId, tags, principal.userId(), principal.role()));
    }

    @GetMapping("/artworks/{artworkId}/cw")
    public ApiResponse<List<String>> getWarnings(@PathVariable Long artworkId) {
        return ApiResponse.ok(service.getArtworkWarnings(artworkId));
    }

    @PutMapping("/cw-preferences")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<UserCwPreference> setPreference(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @Valid @RequestBody CwPrefRequest req) {
        return ApiResponse.ok(service.setUserCwPreference(principal.userId(), req.cwTag(), req.action()));
    }

    @GetMapping("/cw-preferences")
    public ApiResponse<List<UserCwPreference>> listPreferences(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.listUserCwPreferences(principal.userId()));
    }

    public record GuestbookRequest(
            @NotBlank @Pattern(regexp = "^(?i)(USER|FURSONA)$") String targetType,
            @NotNull Long targetId,
            @NotBlank @Size(max = 500) String content) {}
    public record CollectionRequest(@NotBlank @Size(max = 120) String title,
                                    @Size(max = 2000) String description,
                                    @Pattern(regexp = "^(?i)(PUBLIC|PRIVATE)$") String visibility) {}
    public record CollectionItemRequest(@NotNull Long artworkId,
                                        @Size(max = 300) String curatorNote,
                                        int sortOrder) {}
    public record SocialCardRequest(@NotBlank @Size(max = 120) String headline,
                                    @Size(max = 80) String region,
                                    @Size(max = 10) List<@Size(max = 32) String> speciesTags,
                                    @Size(max = 10) List<@Size(max = 32) String> interestTags,
                                    @Size(max = 10) List<@Size(max = 32) String> frequentConventions,
                                    @Size(max = 200) String externalContactHint,
                                    Boolean mutualOnlyContact, Integer ttlDays) {}
    public record CwPrefRequest(@NotBlank @Size(max = 48) String cwTag,
                                @NotBlank @Pattern(regexp = "^(?i)(SHOW|BLUR|HIDE)$") String action) {}
}
