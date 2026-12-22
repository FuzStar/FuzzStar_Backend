package com.fuzstar.backend.identity;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserNotificationPreferenceMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserNotificationPreference;
import com.fuzstar.backend.identity.service.NotificationPreferenceService;
import com.fuzstar.backend.security.auth.NewDeviceAlertService;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationPreferenceAndAlertTest {

    @Test
    void mandatoryGovernanceNoticesCannotBeMuted() {
        UserNotificationPreferenceMapper mapper = mock(UserNotificationPreferenceMapper.class);
        UserNotificationPreference pref = UserNotificationPreference.defaults(1L);
        pref.setInAppEnabled(false);
        pref.setEmailEnabled(false);
        pref.setNotifyNewDeviceLogin(false);
        pref.setNotifySocialInteractions(false);
        when(mapper.selectById(1L)).thenReturn(pref);

        NotificationPreferenceService svc = new NotificationPreferenceService(mapper);
        assertThat(svc.shouldDeliverInApp(1L, "PENALTY")).isTrue();
        assertThat(svc.shouldDeliverInApp(1L, "MODERATION")).isTrue();
        assertThat(svc.shouldDeliverInApp(1L, "NEW_DEVICE_LOGIN")).isFalse();
        assertThat(svc.shouldDeliverInApp(1L, "LIKE")).isFalse();
        assertThat(svc.shouldDeliverEmail(1L, "NEW_DEVICE_LOGIN")).isFalse();
    }

    @SuppressWarnings("unchecked")
    @Test
    void newDeviceAlertShouldRespectUserOptOutAndKnownDevices() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SetOperations<String, String> setOps = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);
        when(setOps.isMember("fs:auth:known_dev:7", "dev-new")).thenReturn(false);
        when(setOps.isMember("fs:auth:known_dev:7", "dev-old")).thenReturn(true);

        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("auth.new_device_alert.enabled")).thenReturn(true);

        NotificationPreferenceService prefSvc = mock(NotificationPreferenceService.class);
        when(prefSvc.shouldDeliverInApp(7L, "NEW_DEVICE_LOGIN")).thenReturn(true);
        when(prefSvc.shouldDeliverEmail(7L, "NEW_DEVICE_LOGIN")).thenReturn(false);

        NotificationService notif = mock(NotificationService.class);
        NewDeviceAlertService alertSvc = new NewDeviceAlertService(redis, cfg, prefSvc, notif, null);

        User u = new User();
        u.setId(7L);
        u.setEmail("fox@example.com");

        assertThat(alertSvc.checkAndAlert(u, "dev-old", "Mozilla")).isFalse();
        verifyNoInteractions(notif);

        assertThat(alertSvc.checkAndAlert(u, "dev-new", "Chrome/130")).isTrue();
        verify(notif).notifyUser(eq(7L), isNull(), eq("NEW_DEVICE_LOGIN"), eq("USER"), eq(7L), anyMap());
    }
}
