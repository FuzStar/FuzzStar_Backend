package com.fuzstar.backend.engagement.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.engagement.model.ConventionMeetup;
import com.fuzstar.backend.engagement.model.ConventionPhotoSpot;
import com.fuzstar.backend.engagement.service.CommunityInteractionService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/engagement/interactions")
@Tag(name = "Engagement - Polls, Photo Spots, Meetups & Reactions")
public class CommunityInteractionController {

    private final CommunityInteractionService service;

    public CommunityInteractionController(CommunityInteractionService service) {
        this.service = service;
    }

    @PostMapping("/polls")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a community interest poll")
    public ApiResponse<Map<String, Object>> createPoll(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @Valid @RequestBody PollRequest req) {
        return ApiResponse.ok(service.createPoll(
                principal.userId(), req.title(), req.scopeType(), req.scopeId(), req.options(),
                req.durationHours() == null ? 72 : req.durationHours()));
    }

    @PostMapping("/polls/{pollId}/vote")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Void> vote(@AuthenticationPrincipal AuthPrincipal principal,
                                  @PathVariable Long pollId,
                                  @RequestParam Long optionId) {
        service.vote(pollId, optionId, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/polls/{pollId}")
    public ApiResponse<Map<String, Object>> getPoll(@PathVariable Long pollId) {
        return ApiResponse.ok(service.getPoll(pollId));
    }

    @PostMapping("/conventions/{conventionId}/photo-spots")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ConventionPhotoSpot> addPhotoSpot(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long conventionId,
                                                         @Valid @RequestBody PhotoSpotRequest req) {
        return ApiResponse.ok(service.addPhotoSpot(
                conventionId, req.title(), req.locationHint(), req.lightingNote(), principal.userId()));
    }

    @GetMapping("/conventions/{conventionId}/photo-spots")
    public ApiResponse<List<ConventionPhotoSpot>> listPhotoSpots(@PathVariable Long conventionId) {
        return ApiResponse.ok(service.listPhotoSpots(conventionId));
    }

    @PostMapping("/conventions/{conventionId}/meetups")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ConventionMeetup> createMeetup(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long conventionId,
                                                      @Valid @RequestBody MeetupRequest req) {
        return ApiResponse.ok(service.createMeetup(
                conventionId, req.title(), req.location(), req.themeNote(), req.meetAt(), principal.userId()));
    }

    @GetMapping("/conventions/{conventionId}/meetups")
    public ApiResponse<List<ConventionMeetup>> listMeetups(@PathVariable Long conventionId) {
        return ApiResponse.ok(service.listMeetups(conventionId));
    }

    @PostMapping("/reactions/toggle")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Toggle a community reaction (PAW, SPARKLE, CAMERA, HUG, HEART, FIRE)")
    public ApiResponse<Map<String, Object>> toggleReaction(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @Valid @RequestBody ReactionRequest req) {
        return ApiResponse.ok(service.toggleReaction(
                req.targetType(), req.targetId(), principal.userId(), req.reactionCode()));
    }

    @GetMapping("/reactions")
    public ApiResponse<Map<String, Long>> summarizeReactions(@RequestParam String targetType, @RequestParam Long targetId) {
        return ApiResponse.ok(service.summarizeReactions(targetType, targetId));
    }

    public record PollRequest(@NotBlank @Size(max = 160) String title,
                              @Pattern(regexp = "^(?i)(GLOBAL|ARTWORK|ANNOUNCEMENT)$") String scopeType,
                              Long scopeId,
                              @NotNull @Size(min = 2, max = 20) List<@NotBlank @Size(max = 120) String> options,
                              @Min(1) @Max(720) Integer durationHours) {}
    public record PhotoSpotRequest(@NotBlank @Size(max = 120) String title,
                                   @Size(max = 200) String locationHint,
                                   @Size(max = 200) String lightingNote) {}
    public record MeetupRequest(@NotBlank @Size(max = 160) String title,
                                @NotBlank @Size(max = 160) String location,
                                @Size(max = 300) String themeNote,
                                @NotNull OffsetDateTime meetAt) {}
    public record ReactionRequest(@NotBlank @Pattern(regexp = "^(?i)(ARTWORK|COMMENT)$") String targetType,
                                  @NotNull Long targetId,
                                  @NotBlank @Size(max = 24) String reactionCode) {}
}
