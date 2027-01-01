package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SmsProvidersGatewayTest {

    @Test
    void allFourProvidersShouldValidateConfigAndSupportDryRun() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        PiiProtectionService pii = new PiiProtectionService("sms-test-secret-0123456789abcdef", null);
        when(cfg.getBoolean("sms.dry_run.enabled")).thenReturn(true);

        AliyunSmsGateway aliyun = new AliyunSmsGateway(cfg, pii);
        AliyunDypnsGateway dypns = new AliyunDypnsGateway(cfg, pii);
        SmsBaoGateway smsBao = new SmsBaoGateway(cfg, pii);
        TencentSmsGateway tencent = new TencentSmsGateway(cfg, pii, JsonMapper.builder().build());

        assertThat(aliyun.isConfigured()).isFalse();
        assertThatThrownBy(() -> aliyun.sendCode("13800138000", "123456"))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.FEATURE_DISABLED);

        // Configure Aliyun SMS
        when(cfg.getString("sms.aliyun.access_key_id")).thenReturn("ak");
        when(cfg.getString("sms.aliyun.access_key_secret")).thenReturn(pii.encrypt("sec"));
        when(cfg.getString("sms.aliyun.sign_name")).thenReturn("FuzzStar");
        when(cfg.getString("sms.aliyun.template_code")).thenReturn("SMS_1");
        assertThat(aliyun.isConfigured()).isTrue();
        aliyun.sendCode("13800138000", "123456");

        // Configure Aliyun DYPNS
        when(cfg.getString("sms.aliyun_dypns.access_key_id")).thenReturn("ak");
        when(cfg.getString("sms.aliyun_dypns.access_key_secret")).thenReturn(pii.encrypt("sec"));
        when(cfg.getString("sms.aliyun_dypns.sign_name")).thenReturn("FuzzStar");
        when(cfg.getString("sms.aliyun_dypns.template_code")).thenReturn("SMS_2");
        assertThat(dypns.supportsExternalVerify()).isTrue();
        dypns.sendCode("13800138000", "654321");
        assertThat(dypns.checkVerifyCode("13800138000", "654321")).isTrue();

        // Configure SMSBao
        when(cfg.getString("sms.smsbao.username")).thenReturn("fox");
        when(cfg.getString("sms.smsbao.api_key")).thenReturn(pii.encrypt("key"));
        assertThat(smsBao.isConfigured()).isTrue();
        smsBao.sendCode("13800138000", "112233");
        assertThat(SmsBaoGateway.describeError("41")).contains("Insufficient balance");

        // Configure Tencent Cloud SMS + TC3 signature
        when(cfg.getString("sms.tencent.secret_id")).thenReturn("sid");
        when(cfg.getString("sms.tencent.secret_key")).thenReturn(pii.encrypt("skey"));
        when(cfg.getString("sms.tencent.sdk_app_id")).thenReturn("1400001");
        when(cfg.getString("sms.tencent.sign_name")).thenReturn("FuzzStar");
        when(cfg.getString("sms.tencent.template_id")).thenReturn("12345");
        assertThat(tencent.isConfigured()).isTrue();
        tencent.sendCode("+8613800138000", "998877");
        String auth = TencentSmsGateway.signTc3("sid", "skey", "sms.tencentcloudapi.com", "{}", 1700000000L);
        assertThat(auth).startsWith("TC3-HMAC-SHA256 Credential=sid/");
    }

    @Test
    void adminSmsControllerShouldEncryptSecretsOnUpdate() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        PiiProtectionService pii = new PiiProtectionService("sms-test-secret-0123456789abcdef", null);
        AdminSmsConfigController ctrl = new AdminSmsConfigController(cfg, pii, List.of(
                new DisabledSmsGateway(),
                new AliyunSmsGateway(cfg, pii),
                new AliyunDypnsGateway(cfg, pii),
                new SmsBaoGateway(cfg, pii),
                new TencentSmsGateway(cfg, pii, JsonMapper.builder().build())
        ), mock(StepUpAuthService.class));
        AuthPrincipal admin = new AuthPrincipal(1L, "admin", "ADMIN", 1, "ACTIVE");
        ctrl.updateProvider(admin, "SMSBAO", Map.of("sms.smsbao.username", "fox", "sms.smsbao.api_key", "raw-api-key"));
        verify(cfg).updateConfig("sms.smsbao.username", "fox", 1L);
        verify(cfg).updateConfig(eq("sms.smsbao.api_key"),
                argThat(v -> v.startsWith("pii:v1:") && !v.contains("raw-api-key")), eq(1L));
    }
}
