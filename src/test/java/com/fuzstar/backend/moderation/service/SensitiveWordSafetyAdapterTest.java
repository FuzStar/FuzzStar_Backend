package com.fuzstar.backend.moderation.service;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SensitiveWordSafetyAdapterTest {

    @Test
    void shouldSanitizeXssAndRespectDynamicConfigToggle() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("moderation.sensitive_word.enabled")).thenReturn(false);

        SensitiveWordSafetyAdapter adapter = new SensitiveWordSafetyAdapter(cfg);
        String stripped = adapter.sanitizePlainText("<script>alert(1)</script>hello wolf");
        assertThat(stripped).isEqualTo("hello wolf");

        String mdClean = adapter.sanitizeMarkdownText("<b>ok</b><img src=x onerror=alert(1)>");
        assertThat(mdClean).doesNotContain("onerror").contains("<b>ok</b>");

        assertThat(adapter.checkText("normal safe community post").decision())
                .isEqualTo(ContentSafetyGateway.Decision.PASS);
    }
}
