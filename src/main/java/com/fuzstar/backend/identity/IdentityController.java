package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import org.springframework.beans.factory.annotation.Autowired;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.InviteCodeMapper;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.InviteCode;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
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
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@Tag(name = "Identity, Privacy & Blocks")
public class IdentityController {

    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final UserBlockMapper blockMapper;
    private final InviteCodeMapper inviteCodeMapper;
    private final DynamicConfigService configService;
    private final AbacPolicyEngine abac;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private AuthStateCache authStateCache;

    public IdentityController(UserMapper userMapper,
                              UserPrivacySettingMapper privacyMapper,
                              UserBlockMapper blockMapper,
                              InviteCodeMapper inviteCodeMapper,
                              DynamicConfigService configService,
                              AbacPolicyEngine abac,
                              JsonMapper jsonMapper) {
        this.userMapper = userMapper;
        this.privacyMapper = privacyMapper;
        this.blockMapper = blockMapper;
        this.inviteCodeMapper = inviteCodeMapper;
        this.configService = configService;
        this.abac = abac;
        this.jsonMapper = jsonMapper;
    }

    @GetMapping("/api/v1/users/me")
    public ApiResponse<Map<String, Object>> me(@AuthenticationPrincipal AuthPrincipal principal) {
        User u = userMapper.selectById(principal.userId());
        if (u == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return ApiResponse.ok(Map.of(
                "id", u.getId(),
                "username", u.getUsername(),
                "nickname", u.getNickname(),
                "email", u.getEmail(),
                "bio", u.getBio(),
                "externalLinks", u.getExternalLinks() == null ? "[]" : u.getExternalLinks(),
                "role", u.getRole(),
                "status", u.getStatus()
        ));
    }

    @GetMapping("/api/v1/users/{username}/profile")
    @Operation(summary = "Get public user profile (enforces privacy settings and bilateral block isolation)")
    public ApiResponse<Map<String, Object>> publicProfile(@PathVariable String username,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        User target = userMapper.findByUsernameActive(username);
        if (target == null || "DELETED".equals(target.getStatus()) || "PENDING_DELETION".equals(target.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        UserPrivacySetting privacy = privacyMapper.selectById(target.getId());
        String visibility = privacy == null ? "PUBLIC" : privacy.getProfileVisibility();
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, target.getId(), visibility, "APPROVED");

        return ApiResponse.ok(Map.of(
                "id", target.getId(),
                "username", target.getUsername(),
                "nickname", target.getNickname(),
                "bio", target.getBio(),
                "externalLinks", target.getExternalLinks() == null ? "[]" : target.getExternalLinks(),
                "createdAt", target.getCreatedAt()
        ));
    }

    @PutMapping("/api/v1/users/me")
    @Operation(summary = "Update profile (validates externalLinks against non-commercial domain whitelist)")
    public ApiResponse<Void> updateProfile(@Valid @RequestBody UpdateProfileRequest req,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        User u = userMapper.selectById(principal.userId());
        if (req.nickname() != null && !req.nickname().isBlank()) {
            u.setNickname(req.nickname().trim());
        }
        if (req.bio() != null) {
            u.setBio(req.bio());
        }
        if (req.externalLinks() != null) {
            validateExternalLinks(req.externalLinks());
            try {
                u.setExternalLinks(jsonMapper.writeValueAsString(req.externalLinks()));
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid external links format");
            }
        }
        u.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(u);
        if (authStateCache != null) authStateCache.evictUser(principal.userId());
        return ApiResponse.ok();
    }

    public void validateExternalLinks(List<ExternalLink> links) {
        List<String> allowedDomains = configService.getCsvList("moderation.external_link_allowed_domains").stream()
                .map(d -> d.toLowerCase(Locale.ROOT))
                .toList();
        for (ExternalLink link : links) {
            URI uri;
            try {
                uri = URI.create(link.url().trim());
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed URL: " + link.url());
            }
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Only HTTP(S) external links are allowed");
            }
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean allowed = allowedDomains.stream().anyMatch(d -> host.equals(d) || host.endsWith("." + d));
            if (!allowed) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "External domain is not in non-commercial whitelist: " + host);
            }
        }
    }

    @GetMapping("/api/v1/users/me/privacy")
    public ApiResponse<UserPrivacySetting> getPrivacy(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(privacyMapper.selectById(principal.userId()));
    }

    @PutMapping("/api/v1/users/me/privacy")
    public ApiResponse<UserPrivacySetting> updatePrivacy(@RequestBody UserPrivacySetting body,
                                                         @AuthenticationPrincipal AuthPrincipal principal) {
        if (body == null) throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Request body required");
        if (body.getProfileVisibility() != null && !List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(body.getProfileVisibility())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid profile visibility");
        }
        if (body.getCommentPermission() != null && !List.of("EVERYONE", "FOLLOWERS_ONLY", "NOBODY").contains(body.getCommentPermission())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid comment permission");
        }
        if (body.getFursonaTagApproval() != null && !List.of("REQUIRE_APPROVAL", "AUTO_APPROVE").contains(body.getFursonaTagApproval())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursona tag approval mode");
        }
        body.setUserId(principal.userId());
        body.setUpdatedAt(OffsetDateTime.now());
        privacyMapper.updateById(body);
        if (authStateCache != null) authStateCache.evictUser(principal.userId());
        return ApiResponse.ok(privacyMapper.selectById(principal.userId()));
    }

    @PostMapping("/api/v1/blocks/{targetUserId}")
    @Operation(summary = "Block a user (bilateral hard isolation)")
    public ApiResponse<Void> block(@PathVariable Long targetUserId,
                                   @AuthenticationPrincipal AuthPrincipal principal) {
        if (principal.userId().equals(targetUserId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot block yourself");
        }
        blockMapper.insertBlock(principal.userId(), targetUserId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/v1/blocks/{targetUserId}")
    public ApiResponse<Void> unblock(@PathVariable Long targetUserId,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        blockMapper.deleteBlock(principal.userId(), targetUserId);
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/blocks")
    public ApiResponse<List<Long>> listBlocks(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(blockMapper.findBlockedIds(principal.userId()));
    }

    @PostMapping("/api/v1/admin/invite-codes")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Generate an invite code")
    public ApiResponse<InviteCode> createInviteCode(@Valid @RequestBody CreateInviteRequest req,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        InviteCode code = new InviteCode();
        code.setCode(HashUtils.randomToken(6).toUpperCase());
        code.setIssuerUserId(principal.userId());
        code.setMaxUses(req.maxUses());
        code.setUsedCount(0);
        code.setExpiresAt(req.expiresAt());
        code.setEnabled(true);
        code.setCreatedAt(OffsetDateTime.now());
        inviteCodeMapper.insert(code);
        return ApiResponse.ok(code);
    }

    public record ExternalLink(@NotBlank @Size(max = 40) String label, @NotBlank @Size(max = 300) String url) {}
    public record UpdateProfileRequest(@Size(max = 64) String nickname, @Size(max = 500) String bio,
                                       @Valid @Size(max = 10) List<ExternalLink> externalLinks) {}
    public record CreateInviteRequest(@Min(1) @Max(1000) int maxUses, OffsetDateTime expiresAt) {}
}
