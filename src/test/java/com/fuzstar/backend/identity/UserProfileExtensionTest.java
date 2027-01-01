package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.identity.mapper.*;
import com.fuzstar.backend.identity.model.AccountDeletionRequest;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.auth.EmailOtpService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class UserProfileExtensionTest {

    private UserMapper userMapper;
    private FursonaMapper fursonaMapper;
    private DynamicConfigService cfg;
    private IdentityController controller;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        fursonaMapper = mock(FursonaMapper.class);
        cfg = mock(DynamicConfigService.class);
        when(cfg.getCsvList("identity.allowed_creator_roles"))
                .thenReturn(List.of("FURRY", "FURSUITER", "ARTIST", "PHOTOGRAPHER", "FURSUIT_MAKER", "WRITER"));
        when(cfg.getInt("identity.max_interest_tags")).thenReturn(3);
        when(cfg.getCsvList("moderation.external_link_allowed_domains")).thenReturn(List.of("bilibili.com"));

        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        when(safety.sanitizePlainText(any())).thenAnswer(i -> i.getArgument(0));

        com.fuzstar.backend.identity.service.IdentityService service =
                new com.fuzstar.backend.identity.service.IdentityService(
                        userMapper,
                        mock(UserPrivacySettingMapper.class),
                        mock(UserBlockMapper.class),
                        mock(InviteCodeMapper.class),
                        cfg,
                        mock(AbacPolicyEngine.class),
                        JsonMapper.builder().build(),
                        fursonaMapper,
                        safety,
                        mock(com.fuzstar.backend.common.cache.AuthStateCache.class)
                );
        controller = new IdentityController(service);
    }

    @Test
    void shouldRejectDisallowedCreatorRoleAndExcessInterestTags() {
        User u = new User();
        u.setId(10L);
        when(userMapper.selectById(10L)).thenReturn(u);
        AuthPrincipal me = new AuthPrincipal(10L, "fox", "USER", 1, "jti");

        var badRole = new IdentityController.UpdateProfileRequest(
                null, null, null, null, null, null,
                List.of("ARTIST", "TICKET_SCALPER"), null, null, null, null, null);
        assertThatThrownBy(() -> controller.updateProfile(badRole, me))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        var tooManyTags = new IdentityController.UpdateProfileRequest(
                null, null, null, null, null, null,
                null, List.of("a", "b", "c", "d"), null, null, null, null);
        assertThatThrownBy(() -> controller.updateProfile(tooManyTags, me))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void shouldEnforcePrimaryFursonaOwnership() {
        User u = new User();
        u.setId(10L);
        when(userMapper.selectById(10L)).thenReturn(u);

        Fursona others = new Fursona();
        others.setId(99L);
        others.setOwnerUserId(20L);
        when(fursonaMapper.selectById(99L)).thenReturn(others);

        AuthPrincipal me = new AuthPrincipal(10L, "fox", "USER", 1, "jti");
        var req = new IdentityController.UpdateProfileRequest(
                null, null, null, null, null, null,
                null, null, 99L, null, null, null);
        assertThatThrownBy(() -> controller.updateProfile(req, me))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void publicProfileShouldHideBirthdayWhenShowBirthdayIsFalse() {
        User target = new User();
        target.setId(20L);
        target.setUsername("wolf");
        target.setNickname("Wolf");
        target.setEmail("secret@example.com");
        target.setBio("hi");
        target.setPronouns("he/him");
        target.setRegion("Shanghai");
        target.setCreatorRoles(List.of("FURSUITER"));
        target.setInterestTags(List.of("wolf", "photo"));
        target.setBirthday(LocalDate.of(2000, 5, 1));
        target.setShowBirthday(false);
        target.setStatus("ACTIVE");
        when(userMapper.findByUsernameActive("wolf")).thenReturn(target);

        Map<String, Object> hidden = controller.publicProfile("wolf", null).data();
        assertThat(hidden).doesNotContainKeys("birthday", "email", "lastLoginAt");
        assertThat(hidden.get("pronouns")).isEqualTo("he/him");
        assertThat(hidden.get("region")).isEqualTo("Shanghai");
        assertThat(hidden.get("creatorRoles")).isEqualTo(List.of("FURSUITER"));

        target.setShowBirthday(true);
        Map<String, Object> visible = controller.publicProfile("wolf", null).data();
        assertThat(visible.get("birthday")).isEqualTo(LocalDate.of(2000, 5, 1));
    }

    @Test
    void accountDeletionShouldClearExtendedProfileFields() {
        AccountDeletionRequestMapper delMapper = mock(AccountDeletionRequestMapper.class);
        UserMapper delUserMapper = mock(UserMapper.class);
        AccountDeletionService delService = new AccountDeletionService(
                delMapper, delUserMapper, cfg, mock(PasswordEncoder.class),
                mock(EmailOtpService.class), mock(RefreshTokenService.class));

        AccountDeletionRequest due = new AccountDeletionRequest();
        due.setId(1L);
        due.setUserId(88L);
        due.setStatus("COOLING_OFF");
        due.setExecuteAfter(OffsetDateTime.now().minusMinutes(1));
        when(delMapper.selectList(any())).thenReturn(List.of(due));

        User u = new User();
        u.setId(88L);
        u.setStatus("PENDING_DELETION");
        u.setSecurityVersion(1);
        u.setAvatarMediaId(1L);
        u.setBannerMediaId(2L);
        u.setPronouns("they/them");
        u.setRegion("Beijing");
        u.setCreatorRoles(List.of("ARTIST"));
        u.setInterestTags(List.of("fox"));
        u.setPrimaryFursonaId(5L);
        u.setBirthday(LocalDate.of(1999, 1, 1));
        u.setShowBirthday(true);
        when(delUserMapper.selectById(88L)).thenReturn(u);

        delService.executeDueDeletions();
        assertThat(u.getAvatarMediaId()).isNull();
        assertThat(u.getBannerMediaId()).isNull();
        assertThat(u.getPronouns()).isEmpty();
        assertThat(u.getRegion()).isEmpty();
        assertThat(u.getCreatorRoles()).isEmpty();
        assertThat(u.getInterestTags()).isEmpty();
        assertThat(u.getPrimaryFursonaId()).isNull();
        assertThat(u.getBirthday()).isNull();
        assertThat(u.getShowBirthday()).isFalse();
    }
}
