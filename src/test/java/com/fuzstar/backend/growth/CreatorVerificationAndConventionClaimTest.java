package com.fuzstar.backend.growth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.growth.mapper.ConventionOrganizerClaimMapper;
import com.fuzstar.backend.growth.mapper.ConventionSubmissionMapper;
import com.fuzstar.backend.growth.mapper.CreatorVerificationMapper;
import com.fuzstar.backend.growth.model.ConventionOrganizerClaim;
import com.fuzstar.backend.growth.model.ConventionSubmission;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.growth.service.ConventionCommunityService;
import com.fuzstar.backend.growth.service.CreatorVerificationService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;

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

        CreatorVerification pending = svc.submitProof(10L, 1L, List.of(100L), List.of("https://pixiv.net/1"), "wip attached");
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

        ConventionCommunityService svc = new ConventionCommunityService(subMapper, claimMapper, conMapper, cfg, audit);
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
}
