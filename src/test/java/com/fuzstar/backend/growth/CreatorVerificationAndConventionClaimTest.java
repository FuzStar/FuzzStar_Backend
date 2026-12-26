package com.fuzstar.backend.growth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.growth.mapper.ConventionOrganizerClaimMapper;
import com.fuzstar.backend.growth.mapper.ConventionSubmissionMapper;
import com.fuzstar.backend.growth.mapper.CreatorVerificationMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.growth.controller.CreatorVerificationController;
import com.fuzstar.backend.growth.model.ConventionOrganizerClaim;
import com.fuzstar.backend.growth.model.ConventionSubmission;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.growth.service.ConventionCommunityService;
import com.fuzstar.backend.growth.service.CreatorVerificationService;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CreatorVerificationAndConventionClaimTest {

    @Test
    void creatorVerificationShouldEnforceConfigCooldownChallengeProofReviewAndRevoke() {
        CreatorVerificationMapper mapper = mock(CreatorVerificationMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);

        when(cfg.getBoolean("verification.creator.enabled")).thenReturn(true);
        when(cfg.getCsvList("verification.creator.allowed_types")).thenReturn(List.of("ARTIST", "FURSUIT_MAKER"));
        when(cfg.getCsvList("verification.creator.allowed_platforms")).thenReturn(List.of("BILIBILI", "PIXIV"));
        when(cfg.getInt("verification.creator.reject_cooldown_days")).thenReturn(7);
        when(cfg.getInt("verification.creator.challenge_ttl_hours")).thenReturn(24);
        when(cfg.getInt("verification.creator.min_proof_media")).thenReturn(1);
        when(mapper.selectOne(any())).thenReturn(null);

        CreatorVerificationService svc = new CreatorVerificationService(mapper, cfg, audit);
        MediaOwnershipGuard mediaGuard = mock(MediaOwnershipGuard.class);
        ReflectionTestUtils.setField(svc, "mediaOwnershipGuard", mediaGuard);

        assertThatThrownBy(() -> svc.issueChallenge(1L, "UNKNOWN", "BILIBILI", "https://space.bilibili.com/1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.issueChallenge(1L, "ARTIST", "BILIBILI", "http://insecure.example/1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        CreatorVerification ticket = svc.issueChallenge(1L, "ARTIST", "BILIBILI", "https://space.bilibili.com/1");
        ticket.setId(10L);
        assertThat(ticket.getChallengeCode()).startsWith("FS-VERIFY-");
        when(mapper.selectById(10L)).thenReturn(ticket);

        assertThatThrownBy(() -> svc.submitProof(10L, 1L, List.of(), List.of(), "no proof"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.submitProof(10L, 1L, List.of(100L, 100L), List.of(), "duplicate"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.submitProof(10L, 1L, List.of(100L), List.of("javascript:alert(1)"), "bad url"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.submitProof(10L, 1L, List.of(100L), List.of("https://user:pass@evil.example/x"), "cred url"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        doThrow(new BusinessException(ErrorCode.FORBIDDEN, "Cannot reference another user's media asset"))
                .when(mediaGuard).assertOwned(1L, 999L);
        assertThatThrownBy(() -> svc.submitProof(10L, 1L, List.of(999L), List.of("https://pixiv.net/1"), "stolen"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        CreatorVerification pending = svc.submitProof(10L, 1L, List.of(100L), List.of("https://pixiv.net/1"), "wip attached");
        verify(mediaGuard).assertOwned(1L, 100L);
        assertThat(pending.getStatus()).isEqualTo("PENDING_REVIEW");

        CreatorVerification approved = svc.review(10L, 2L, true, "verified WIP");
        assertThat(approved.getStatus()).isEqualTo("APPROVED");

        CreatorVerification revoked = svc.revoke(10L, 2L, "AI violation");
        assertThat(revoked.getStatus()).isEqualTo("REVOKED");
    }

    @Test
    void conventionSubmissionAndOrganizerClaimShouldTransitionCleanly() {
        ConventionSubmissionMapper subMapper = mock(ConventionSubmissionMapper.class);
        ConventionOrganizerClaimMapper claimMapper = mock(ConventionOrganizerClaimMapper.class);
        ConventionMapper conMapper = mock(ConventionMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);

        when(cfg.getBoolean("convention.submission.enabled")).thenReturn(true);
        when(cfg.getBoolean("convention.claim.enabled")).thenReturn(true);
        when(cfg.getInt("convention.claim.challenge_ttl_hours")).thenReturn(24);
        when(conMapper.selectCount(any())).thenReturn(0L);
        Convention published = new Convention();
        published.setId(99L);
        published.setStatus("PUBLISHED");
        when(conMapper.selectById(99L)).thenReturn(published);

        ConventionCommunityService svc = new ConventionCommunityService(subMapper, claimMapper, conMapper, cfg, audit);

        assertThatThrownBy(() -> svc.submit(1L, "NEW_CONVENTION", null, "Bad_Slug!", "FurryCon 2027",
                "Shanghai", "Expo", LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 3),
                "https://con.example", "https://bilibili.com/opus/1", "Pure info"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.submit(1L, "NEW_CONVENTION", null, "furry-con-2027", "FurryCon 2027",
                "Shanghai", "Expo", LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 3),
                "javascript:alert(1)", "https://bilibili.com/opus/1", "Pure info"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.submit(1L, "CORRECTION", null, "", "FurryCon 2027",
                "Shanghai", "Expo", LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 3),
                "https://con.example", "https://bilibili.com/opus/1", "Fix date"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.submit(1L, "NEW_CONVENTION", null, "furry-con-2027", "   ",
                "Shanghai", "Expo", LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 3),
                "https://con.example", "https://bilibili.com/opus/1", "Blank name"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        ConventionSubmission sub = svc.submit(1L, "NEW_CONVENTION", null, "furry-con-2027", "FurryCon 2027",
                "Shanghai", "Expo", LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 3),
                "https://con.example", "https://bilibili.com/opus/1", "Pure info");
        sub.setId(20L);
        when(subMapper.selectById(20L)).thenReturn(sub);
        assertThat(svc.reviewSubmission(20L, 2L, true, "looks good").getStatus()).isEqualTo("APPROVED");
        verify(conMapper).insert(any(com.fuzstar.backend.convention.model.Convention.class));

        ConventionOrganizerClaim claim = svc.issueClaim(99L, 3L, "BILIBILI", "https://space.bilibili.com/99");
        claim.setId(30L);
        claim.setChallengeExpiresAt(OffsetDateTime.now().plusHours(2));
        assertThat(claim.getChallengeCode()).startsWith("FS-CON-");
        when(claimMapper.selectById(30L)).thenReturn(claim);
        assertThat(svc.submitClaim(30L, 3L).getStatus()).isEqualTo("PENDING_REVIEW");
        assertThat(svc.reviewClaim(30L, 2L, true, "matched code").getStatus()).isEqualTo("APPROVED");
    }

    @Test
    void publicCreatorBadgeDtoShouldExcludePrivateTicketFields() {
        CreatorVerificationService service = mock(CreatorVerificationService.class);
        CreatorVerification ticket = new CreatorVerification();
        ticket.setId(1L);
        ticket.setUserId(2L);
        ticket.setCreatorType("ARTIST");
        ticket.setExternalPlatform("BILIBILI");
        ticket.setExternalProfileUrl("https://space.bilibili.com/2");
        ticket.setStatus("APPROVED");
        ticket.setChallengeCode("FS-VERIFY-SECRET");
        ticket.setProofMediaIds(List.of(7L));
        ticket.setPortfolioUrls(List.of("https://pixiv.net/2"));
        ticket.setNote("private note");
        ticket.setReviewerId(9L);
        ticket.setReviewNote("internal review note");
        when(service.listApprovedBadges(2L)).thenReturn(List.of(ticket));

        CreatorVerificationController controller = new CreatorVerificationController(service);
        var badges = controller.badges(2L).data();
        assertThat(badges).hasSize(1);
        assertThat(badges.get(0).externalProfileUrl()).isEqualTo("https://space.bilibili.com/2");
        assertThat(CreatorVerificationController.PublicCreatorBadge.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("id", "userId", "creatorType", "externalPlatform",
                        "externalProfileUrl", "status", "reviewedAt")
                .doesNotContain("challengeCode", "proofMediaIds", "portfolioUrls", "note",
                        "reviewerId", "reviewNote", "revokeReason");
    }
}
