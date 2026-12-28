package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.InviteCodeMapper;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExternalLinkValidationTest {

    @Test
    void shouldAllowWhitelistedDomainsAndRejectUnlistedDomains() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getCsvList("moderation.external_link_allowed_domains"))
                .thenReturn(List.of("bilibili.com", "weibo.com"));

        com.fuzstar.backend.identity.service.IdentityService service =
                new com.fuzstar.backend.identity.service.IdentityService(
                        mock(UserMapper.class),
                        mock(UserPrivacySettingMapper.class),
                        mock(UserBlockMapper.class),
                        mock(InviteCodeMapper.class),
                        cfg,
                        mock(AbacPolicyEngine.class),
                        JsonMapper.builder().build()
                );
        IdentityController controller = new IdentityController(service);

        assertThatCode(() -> controller.validateExternalLinks(List.of(
                new IdentityController.ExternalLink("Bilibili", "https://space.bilibili.com/12345"),
                new IdentityController.ExternalLink("Weibo", "https://weibo.com/u/12345")
        ))).doesNotThrowAnyException();

        assertThatThrownBy(() -> controller.validateExternalLinks(List.of(
                new IdentityController.ExternalLink("Shop", "https://evil-ticket-shop.com/buy")
        )))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
