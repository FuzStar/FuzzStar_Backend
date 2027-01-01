package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.identity.model.InviteCode;
import com.fuzstar.backend.identity.model.UserNotificationPreference;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.identity.service.IdentityService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Identity, Privacy & Blocks")
public class IdentityController {

    private final IdentityService identityService;

    public IdentityController(IdentityService identityService) {
        this.identityService = identityService;
    }

    @GetMapping("/api/v1/users/me")
    public ApiResponse<Map<String, Object>> me(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(identityService.me(principal.userId()));
    }

    @GetMapping("/api/v1/users/{username}/profile")
    @Operation(summary = "Get public user profile (enforces privacy settings, birthday visibility, and bilateral block isolation)")
    public ApiResponse<Map<String, Object>> publicProfile(@PathVariable String username,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(identityService.publicProfile(username, viewerId, role));
    }

    @PutMapping("/api/v1/users/me")
    @Operation(summary = "Update profile (validates creatorRoles, interestTags, primaryFursonaId, and externalLinks whitelist)")
    public ApiResponse<Void> updateProfile(@Valid @RequestBody UpdateProfileRequest req,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        identityService.updateProfile(principal.userId(), req);
        return ApiResponse.ok();
    }

    public void validateExternalLinks(List<ExternalLink> links) {
        identityService.validateExternalLinks(links);
    }

    @GetMapping("/api/v1/users/me/notification-preferences")
    @Operation(summary = "Get current user's customizable notification preferences")
    public ApiResponse<UserNotificationPreference> getNotificationPreferences(
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(identityService.getNotificationPreferences(principal.userId()));
    }

    @PutMapping("/api/v1/users/me/notification-preferences")
    @Operation(summary = "Update current user's customizable notification preferences")
    public ApiResponse<UserNotificationPreference> updateNotificationPreferences(
            @Valid @RequestBody UpdateNotificationPreferenceRequest body,
            @AuthenticationPrincipal AuthPrincipal principal) {
        UserNotificationPreference pref = new UserNotificationPreference();
        pref.setInAppEnabled(body.inAppEnabled());
        pref.setEmailEnabled(body.emailEnabled());
        pref.setNotifyNewDeviceLogin(body.notifyNewDeviceLogin());
        pref.setNotifySecurityAlerts(body.notifySecurityAlerts());
        pref.setNotifySocialInteractions(body.notifySocialInteractions());
        pref.setNotifyTagClaims(body.notifyTagClaims());
        pref.setNotifyCoauthorInvites(body.notifyCoauthorInvites());
        pref.setNotifyAnnouncements(body.notifyAnnouncements());
        return ApiResponse.ok(identityService.updateNotificationPreferences(principal.userId(), pref));
    }

    @GetMapping("/api/v1/users/me/privacy")
    public ApiResponse<UserPrivacySetting> getPrivacy(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(identityService.getPrivacy(principal.userId()));
    }

    @PutMapping("/api/v1/users/me/privacy")
    public ApiResponse<UserPrivacySetting> updatePrivacy(@Valid @RequestBody UpdatePrivacyRequest body,
                                                         @AuthenticationPrincipal AuthPrincipal principal) {
        UserPrivacySetting setting = new UserPrivacySetting();
        setting.setProfileVisibility(body.profileVisibility());
        setting.setCommentPermission(body.commentPermission());
        setting.setFursonaTagApproval(body.fursonaTagApproval());
        setting.setDefaultWatermarkOn(body.defaultWatermarkOn());
        return ApiResponse.ok(identityService.updatePrivacy(principal.userId(), setting));
    }

    @PostMapping("/api/v1/blocks/{targetUserId}")
    @Operation(summary = "Block a user (bilateral hard isolation)")
    public ApiResponse<Void> block(@PathVariable Long targetUserId,
                                   @AuthenticationPrincipal AuthPrincipal principal) {
        identityService.block(principal.userId(), targetUserId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/v1/blocks/{targetUserId}")
    public ApiResponse<Void> unblock(@PathVariable Long targetUserId,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        identityService.unblock(principal.userId(), targetUserId);
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/blocks")
    public ApiResponse<List<Long>> listBlocks(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(identityService.listBlocks(principal.userId()));
    }

    @PostMapping("/api/v1/admin/invite-codes")
    @PreAuthorize("@rbac.hasPerm('user:manage')")
    @Operation(summary = "Generate an invite code")
    public ApiResponse<InviteCode> createInviteCode(@Valid @RequestBody CreateInviteRequest req,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(identityService.createInviteCode(principal.userId(), req.maxUses(), req.expiresAt()));
    }

    public record ExternalLink(@NotBlank @Size(max = 40) String label, @NotBlank @Size(max = 300) String url) {}
    public record UpdateProfileRequest(
            @Size(max = 64) String nickname,
            @Size(max = 500) String bio,
            Long avatarMediaId,
            Long bannerMediaId,
            @Size(max = 32) String pronouns,
            @Size(max = 64) String region,
            List<String> creatorRoles,
            String creatorStatusBadge,
            Boolean creatorDirectoryListed,
            List<String> interestTags,
            Long primaryFursonaId,
            LocalDate birthday,
            Boolean showBirthday,
            @Valid @Size(max = 10) List<ExternalLink> externalLinks
    ) {
        public UpdateProfileRequest(String nickname, String bio, Long avatarMediaId, Long bannerMediaId,
                                    String pronouns, String region, List<String> creatorRoles,
                                    List<String> interestTags, Long primaryFursonaId,
                                    LocalDate birthday, Boolean showBirthday, List<ExternalLink> externalLinks) {
            this(nickname, bio, avatarMediaId, bannerMediaId, pronouns, region, creatorRoles,
                    null, null, interestTags, primaryFursonaId, birthday, showBirthday, externalLinks);
        }
    }
    public record CreateInviteRequest(@Min(1) @Max(1000) int maxUses, OffsetDateTime expiresAt) {}
    public record UpdateNotificationPreferenceRequest(
            Boolean inAppEnabled,
            Boolean emailEnabled,
            Boolean notifyNewDeviceLogin,
            Boolean notifySecurityAlerts,
            Boolean notifySocialInteractions,
            Boolean notifyTagClaims,
            Boolean notifyCoauthorInvites,
            Boolean notifyAnnouncements
    ) {}
    public record UpdatePrivacyRequest(
            @Size(max = 24) String profileVisibility,
            @Size(max = 24) String commentPermission,
            @Size(max = 24) String fursonaTagApproval,
            Boolean defaultWatermarkOn
    ) {}
}
