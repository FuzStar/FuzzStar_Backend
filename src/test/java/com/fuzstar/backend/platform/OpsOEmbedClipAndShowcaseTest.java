package com.fuzstar.backend.platform;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.media.pipeline.ShortClipValidator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpsOEmbedClipAndShowcaseTest {

    @Test
    void shortClipValidatorShouldDetectMagicBytesAndEnforceLimits() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("media.clip.enabled")).thenReturn(true);
        when(cfg.getLong("media.clip.max_size_bytes")).thenReturn(10_000_000L);
        when(cfg.getInt("media.clip.max_duration_seconds")).thenReturn(30);

        ShortClipValidator validator = new ShortClipValidator(cfg);
        byte[] gif = new byte[]{'G', 'I', 'F', '8', '9', 'a', 0, 0, 0, 0, 0, 0};
        byte[] mp4 = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] webm = new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] bad = new byte[]{'P', 'K', 3, 4, 0, 0, 0, 0, 0, 0, 0, 0};

        assertThat(validator.validate(gif, 5000, 10)).isEqualTo("image/gif");
        assertThat(validator.validate(mp4, 5000, 15)).isEqualTo("video/mp4");
        assertThat(validator.validate(webm, 5000, 20)).isEqualTo("video/webm");

        assertThatThrownBy(() -> validator.validate(bad, 5000, 10))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.UNSUPPORTED_MEDIA);

        assertThatThrownBy(() -> validator.validate(mp4, 5000, 60))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
