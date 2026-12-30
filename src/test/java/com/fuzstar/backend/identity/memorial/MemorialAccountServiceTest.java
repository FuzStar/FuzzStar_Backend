package com.fuzstar.backend.identity.memorial;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.approval.model.AdminApprovalRequest;
import com.fuzstar.backend.compliance.approval.service.FourEyesApprovalService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.memorial.mapper.MemorialRequestMapper;
import com.fuzstar.backend.identity.memorial.mapper.UserMemorialProfileMapper;
import com.fuzstar.backend.identity.memorial.model.MemorialRequest;
import com.fuzstar.backend.identity.memorial.model.UserMemorialProfile;
import com.fuzstar.backend.identity.memorial.service.MemorialAccountService;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MemorialAccountServiceTest {

    private UserMapper userMapper;
    private UserMemorialProfileMapper profileMapper;
    private MemorialRequestMapper requestMapper;
    private FourEyesApprovalService fourEyesApprovalService;
    private DynamicConfigService configService;
    private RefreshTokenService refreshTokenService;
    private AuditLogService auditLogService;
    private AuthStateCache authStateCache;
    private MemorialAccountService service;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        profileMapper = mock(UserMemorialProfileMapper.class);
        requestMapper = mock(MemorialRequestMapper.class);
        fourEyesApprovalService = mock(FourEyesApprovalService.class);
        configService = mock(DynamicConfigService.class);
        refreshTokenService = mock(RefreshTokenService.class);
        auditLogService = mock(AuditLogService.class);
        authStateCache = mock(AuthStateCache.class);

        when(configService.getBoolean("feature.memorial_account.enabled")).thenReturn(true);
        when(configService.getInt("memorial.evidence_retention_days")).thenReturn(30);
        when(configService.getBoolean("memorial.noindex_enabled")).thenReturn(true);
        when(configService.getBoolean("memorial.allow_tribute_notes")).thenReturn(true);

        service = new MemorialAccountService(
                userMapper, profileMapper, requestMapper, fourEyesApprovalService,
                configService, refreshTokenService, auditLogService);
        service.setAuthStateCache(authStateCache);
    }

    private User user(long id, String username, String status) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setNickname("StarWolf");
        u.setStatus(status);
        u.setSecurityVersion(2);
        return u;
    }

    @Test
    void submitRequestShouldFailWhenFeatureDisabled() {
        when(configService.getBoolean("feature.memorial_account.enabled")).thenReturn(false);
        assertThatThrownBy(() -> service.submitRequest(10L, new MemorialAccountService.SubmitRequestCmd(
                99L, "fam@example.com", "FAMILY", "MEMORIALIZE", "reason", null, null, "RIP")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FEATURE_DISABLED);
    }

    @Test
    void submitAndApproveMemorializeShouldEnforceFourEyesAndRevokeSessions() {
        User target = user(99L, "starwolf", "ACTIVE");
        when(userMapper.selectById(99L)).thenReturn(target);
        when(requestMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            MemorialRequest r = inv.getArgument(0);
            r.setId(500L);
            return 1;
        }).when(requestMapper).insert(any(MemorialRequest.class));

        AdminApprovalRequest approval = new AdminApprovalRequest();
        approval.setId(700L);
        when(fourEyesApprovalService.submit(eq(10L), eq("MEMORIAL_MEMORIALIZE"), eq("USER"), eq("99"), any(), any()))
                .thenReturn(approval);

        var submitted = service.submitRequest(10L, new MemorialAccountService.SubmitRequestCmd(
                99L, "fam@example.com", "FAMILY", "MEMORIALIZE", "passed away", 888L, LocalDate.of(2026, 1, 15), "Forever remembered"));
        assertThat(submitted.id()).isEqualTo(500L);
        assertThat(submitted.approvalRequestId()).isEqualTo(700L);
        assertThat(submitted.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(submitted.evidenceExpiresAt()).isNotNull();

        MemorialRequest stored = new MemorialRequest();
        stored.setId(500L);
        stored.setTargetUserId(99L);
        stored.setRequesterUserId(10L);
        stored.setRequestType("MEMORIALIZE");
        stored.setStatus("PENDING_APPROVAL");
        stored.setApprovalRequestId(700L);
        stored.setEpitaph("Forever remembered");
        stored.setMemorialDate(LocalDate.of(2026, 1, 15));
        when(requestMapper.selectById(500L)).thenReturn(stored);

        // Self-approval blocked by FourEyesApprovalService
        doThrow(new BusinessException(ErrorCode.FORBIDDEN, "Four-eyes policy forbids self-approval"))
                .when(fourEyesApprovalService).approve(700L, 10L, "self");
        assertThatThrownBy(() -> service.approveRequest(500L, 10L, "self"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        // Different admin approves
        when(fourEyesApprovalService.approve(700L, 20L, "verified")).thenReturn(approval);
        var approved = service.approveRequest(500L, 20L, "verified");
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(target.getStatus()).isEqualTo(MemorialAccountService.STATUS_MEMORIALIZED);
        assertThat(target.getSecurityVersion()).isEqualTo(3);
        verify(refreshTokenService).revokeAllForUser(99L);
        verify(authStateCache).evictUser(99L);
        verify(profileMapper).insert(any(UserMemorialProfile.class));
    }

    @Test
    void approveReverseShouldRestoreActiveAndDeleteProfile() {
        User target = user(99L, "starwolf", "MEMORIALIZED");
        when(userMapper.selectById(99L)).thenReturn(target);

        MemorialRequest req = new MemorialRequest();
        req.setId(501L);
        req.setTargetUserId(99L);
        req.setRequesterUserId(10L);
        req.setRequestType("REVERSE");
        req.setStatus("PENDING_APPROVAL");
        req.setApprovalRequestId(701L);
        when(requestMapper.selectById(501L)).thenReturn(req);

        var approved = service.approveRequest(501L, 20L, "identity verified");
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(target.getStatus()).isEqualTo("ACTIVE");
        assertThat(target.getSecurityVersion()).isEqualTo(3);
        verify(profileMapper).deleteById(99L);
        verify(authStateCache).evictUser(99L);
    }

    @Test
    void getPublicMemorialShouldReturnProfileForMemorializedUser() {
        User target = user(99L, "starwolf", "MEMORIALIZED");
        when(userMapper.findByUsernameActive("starwolf")).thenReturn(target);
        UserMemorialProfile profile = new UserMemorialProfile();
        profile.setUserId(99L);
        profile.setMemorializedAt(OffsetDateTime.now());
        profile.setEpitaph("Rest in peace");
        profile.setNoindex(true);
        when(profileMapper.selectById(99L)).thenReturn(profile);

        var view = service.getPublicMemorialByUsername("starwolf");
        assertThat(view.username()).isEqualTo("starwolf");
        assertThat(view.epitaph()).isEqualTo("Rest in peace");
        assertThat(view.noindex()).isTrue();
        assertThat(view.allowTributeNotes()).isTrue();
    }

    @Test
    void submitShouldRejectDuplicatePendingAndInvalidTypeAndRejectFlowShouldWork() {
        User target = user(99L, "starwolf", "ACTIVE");
        when(userMapper.selectById(99L)).thenReturn(target);
        when(requestMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.submitRequest(10L, new MemorialAccountService.SubmitRequestCmd(
                99L, "fam@example.com", "FAMILY", "MEMORIALIZE", "dup", null, null, "")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        assertThatThrownBy(() -> service.submitRequest(10L, new MemorialAccountService.SubmitRequestCmd(
                99L, "fam@example.com", "FAMILY", "UNKNOWN", "bad", null, null, "")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        MemorialRequest req = new MemorialRequest();
        req.setId(502L);
        req.setTargetUserId(99L);
        req.setStatus("PENDING_APPROVAL");
        req.setApprovalRequestId(702L);
        when(requestMapper.selectById(502L)).thenReturn(req);

        var rejected = service.rejectRequest(502L, 20L, "insufficient evidence");
        assertThat(rejected.status()).isEqualTo("REJECTED");
        verify(fourEyesApprovalService).reject(702L, 20L, "insufficient evidence");
    }
}
