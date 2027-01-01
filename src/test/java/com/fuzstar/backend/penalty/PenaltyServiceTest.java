package com.fuzstar.backend.penalty;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.social.service.NotificationService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.penalty.mapper.PenaltyAppealMapper;
import com.fuzstar.backend.penalty.mapper.PenaltyPledgeMapper;
import com.fuzstar.backend.penalty.mapper.UserPenaltyMapper;
import com.fuzstar.backend.penalty.model.PenaltyPledge;
import com.fuzstar.backend.penalty.model.UserPenalty;
import com.fuzstar.backend.security.auth.EmailOtpService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PenaltyServiceTest {

    private UserPenaltyMapper penaltyMapper;
    private PenaltyPledgeMapper pledgeMapper;
    private UserMapper userMapper;
    private RefreshTokenService refreshTokenService;
    private DynamicConfigService configService;
    private PenaltyService service;

    @BeforeEach
    void setUp() {
        penaltyMapper = mock(UserPenaltyMapper.class);
        pledgeMapper = mock(PenaltyPledgeMapper.class);
        userMapper = mock(UserMapper.class);
        refreshTokenService = mock(RefreshTokenService.class);
        configService = mock(DynamicConfigService.class);
        service = new PenaltyService(
                penaltyMapper,
                mock(PenaltyAppealMapper.class),
                pledgeMapper,
                userMapper,
                refreshTokenService,
                mock(EmailOtpService.class),
                mock(PasswordEncoder.class),
                configService,
                mock(AuditLogService.class),
                mock(NotificationService.class),
                mock(com.fuzstar.backend.common.cache.AuthStateCache.class)
        );
    }

    @Test
    void forceOfflineShouldIncrementSecurityVersionAndRevokeAllTokens() {
        User target = new User();
        target.setId(10L);
        target.setEmail("user@example.com");
        when(userMapper.selectById(10L)).thenReturn(target);
        service.issuePenalty(10L, "FORCE_OFFLINE", List.of(), List.of("VERIFICATION"),
                "Suspicious login", "", null, 1L);
        verify(userMapper).incrementSecurityVersion(10L);
        verify(refreshTokenService).revokeAllForUser(10L);
    }

    @Test
    void irrevocablePenaltyShouldRejectUnbanAndAppeal() {
        UserPenalty p = new UserPenalty();
        p.setId(99L);
        p.setUserId(10L);
        p.setStatus("ACTIVE");
        p.setUnbanMethods(List.of("IRREVOCABLE"));
        when(penaltyMapper.selectById(99L)).thenReturn(p);

        assertThatThrownBy(() -> service.submitAppeal(99L, 10L, "please"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PENALTY_IRREVOCABLE);
    }

    @Test
    void pledgeUnbanShouldRecordPledgeAndLiftPenalty() {
        UserPenalty p = new UserPenalty();
        p.setId(100L);
        p.setUserId(10L);
        p.setStatus("ACTIVE");
        p.setUnbanMethods(List.of("PLEDGE"));
        when(penaltyMapper.selectById(100L)).thenReturn(p);
        when(configService.getString("penalty.pledge.version")).thenReturn("v1");
        when(configService.getString("penalty.pledge.require_exact_phrase")).thenReturn("我承诺遵守社区规范");
        when(configService.getString("penalty.pledge.template")).thenReturn("Template");

        UserPenalty lifted = service.unbanByPledge(100L, 10L, "v1", "我承诺遵守社区规范", "127.0.0.1");
        assertThat(lifted.getStatus()).isEqualTo("LIFTED");
        assertThat(lifted.getLiftedByMethod()).isEqualTo("PLEDGE");
        verify(pledgeMapper).insert(any(PenaltyPledge.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void banWithHideRecentContentShouldHideRecentPublicArtworks() {
        User target = new User();
        target.setId(10L);
        target.setEmail("user@example.com");
        when(userMapper.selectById(10L)).thenReturn(target);

        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        ReflectionTestUtils.setField(service, "artworkMapper", artworkMapper);
        when(configService.getInt("penalty.ban.auto_hide_recent_days")).thenReturn(30);
        when(artworkMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(2);

        service.issuePenalty(10L, "BAN", List.of(), List.of("APPEAL"),
                "Spam", "", null, 1L, false);
        verify(artworkMapper, never()).update(isNull(), any(UpdateWrapper.class));

        service.issuePenalty(10L, "BAN", List.of(), List.of("APPEAL"),
                "Severe spam", "", null, 1L, true);
        verify(artworkMapper, times(1)).update(isNull(), any(UpdateWrapper.class));
    }
}
