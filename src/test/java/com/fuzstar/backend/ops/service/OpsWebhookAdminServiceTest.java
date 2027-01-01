package com.fuzstar.backend.ops.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.ops.mapper.OpsWebhookMapper;
import com.fuzstar.backend.ops.model.OpsWebhook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OpsWebhookAdminServiceTest {

    @Mock
    private OpsWebhookMapper mapper;
    @InjectMocks
    private OpsWebhookAdminService service;

    @Test
    void list_masksNonBlankSecretsAndLeavesBlankEmpty() {
        OpsWebhook withSecret = new OpsWebhook();
        withSecret.setSecretKey("super-secret");
        OpsWebhook blankSecret = new OpsWebhook();
        blankSecret.setSecretKey("   ");
        when(mapper.selectList(any())).thenReturn(List.of(withSecret, blankSecret));

        List<OpsWebhook> result = service.list();

        assertThat(result).extracting(OpsWebhook::getSecretKey).containsExactly("***", "");
    }

    @Test
    void create_httpOrLocalhostUrl_throwsValidationFailedBeforeInsert() {
        assertThatThrownBy(() -> service.create("Bad", "http://127.0.0.1/hook", "sec", List.of("*"), true, 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(mapper, never()).insert(any(OpsWebhook.class));
    }

    @Test
    void create_validHttpsWebhook_defaultsEventTypesAndMasksReturnedSecret() {
        OpsWebhook created = service.create(
                "  Ops Alert  ", "https://93.184.216.34/webhook", "  my-secret  ", null, null, 99L);

        ArgumentCaptor<OpsWebhook> captor = ArgumentCaptor.forClass(OpsWebhook.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("Ops Alert");
        assertThat(captor.getValue().getTargetUrl()).isEqualTo("https://93.184.216.34/webhook");
        assertThat(captor.getValue().getEventTypes()).containsExactly("*");
        assertThat(captor.getValue().getEnabled()).isTrue();
        assertThat(captor.getValue().getCreatedBy()).isEqualTo(99L);
        assertThat(created.getSecretKey()).isEqualTo("***");
    }

    @Test
    void delete_missingWebhook_throwsNotFound() {
        when(mapper.deleteById(404L)).thenReturn(0);

        assertThatThrownBy(() -> service.delete(404L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void delete_existingWebhook_succeeds() {
        when(mapper.deleteById(12L)).thenReturn(1);

        service.delete(12L);

        verify(mapper).deleteById(12L);
    }
}
