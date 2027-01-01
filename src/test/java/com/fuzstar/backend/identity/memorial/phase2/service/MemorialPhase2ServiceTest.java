package com.fuzstar.backend.identity.memorial.phase2.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.memorial.phase2.mapper.MemorialFeaturedItemMapper;
import com.fuzstar.backend.identity.memorial.phase2.mapper.MemorialTributeMapper;
import com.fuzstar.backend.identity.memorial.phase2.mapper.UserLegacyContactMapper;
import com.fuzstar.backend.identity.memorial.phase2.model.MemorialTribute;
import com.fuzstar.backend.identity.memorial.phase2.model.UserLegacyContact;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MemorialPhase2ServiceTest {

    @Mock
    private UserLegacyContactMapper legacyContactMapper;
    @Mock
    private MemorialTributeMapper tributeMapper;
    @Mock
    private MemorialFeaturedItemMapper featuredItemMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private DynamicConfigService configService;
    @Mock
    private AuditLogService auditLogService;
    @InjectMocks
    private MemorialPhase2Service service;

    @Test
    void designateLegacyContact_self_throwsValidationFailed() {
        when(configService.getBoolean("memorial.legacy_contact.enabled", true)).thenReturn(true);

        assertThatThrownBy(() -> service.designateLegacyContact(1L, 1L, "self"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void designateLegacyContact_validTarget_createsPendingRecord() {
        when(configService.getBoolean("memorial.legacy_contact.enabled", true)).thenReturn(true);
        when(userMapper.selectById(2L)).thenReturn(new User());
        when(legacyContactMapper.selectOne(any())).thenReturn(null);

        UserLegacyContact lc = service.designateLegacyContact(1L, 2L, "  trusted friend  ");

        assertThat(lc.getStatus()).isEqualTo("PENDING");
        assertThat(lc.getNote()).isEqualTo("trusted friend");
        verify(legacyContactMapper).insert(lc);
    }

    @Test
    void respondLegacyContact_wrongUser_throwsForbidden() {
        UserLegacyContact lc = new UserLegacyContact();
        lc.setId(5L);
        lc.setContactUserId(2L);
        when(legacyContactMapper.selectById(5L)).thenReturn(lc);

        assertThatThrownBy(() -> service.respondLegacyContact(99L, 5L, true))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void submitTribute_dailyLimitReached_throwsRateLimited() {
        when(configService.getBoolean("memorial.tributes.enabled", true)).thenReturn(true);
        when(configService.getInt("memorial.tributes.daily_limit_per_user", 5)).thenReturn(3);
        when(tributeMapper.selectCount(any())).thenReturn(3L);

        assertThatThrownBy(() -> service.submitTribute(1L, 2L, "FLOWER", "RIP"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    void reviewTribute_approve_setsVisibleAndRecordsAudit() {
        MemorialTribute t = new MemorialTribute();
        t.setId(7L);
        t.setMemorialUserId(2L);
        t.setStatus("PENDING");
        when(tributeMapper.selectById(7L)).thenReturn(t);

        MemorialTribute reviewed = service.reviewTribute(1L, 7L, true);

        assertThat(reviewed.getStatus()).isEqualTo("VISIBLE");
        verify(tributeMapper).updateById(t);
        verify(auditLogService).record(eq(1L), eq("MEMORIAL_TRIBUTE_APPROVED"), eq("MEMORIAL_TRIBUTE"), eq(7L), any());
    }

    @Test
    void addFeaturedItem_invalidItemType_throwsValidationFailed() {
        assertThatThrownBy(() -> service.addFeaturedItem(1L, 2L, "COMMENT", 10L, 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
