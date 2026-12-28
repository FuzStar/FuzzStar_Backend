package com.fuzstar.backend.ops;

import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.controller.RssFeedController;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.ops.service.OpsWebhookService;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RssAndOpsWebhookTest {

    @Test
    void rssRenderShouldEscapeXml() {
        SecurityProperties props = new SecurityProperties();
        props.setPublicUrl("https://fuzzstar.org");
        com.fuzstar.backend.community.service.RssFeedService rssService =
                new com.fuzstar.backend.community.service.RssFeedService(null, null, null, props);
        RssFeedController ctrl = new RssFeedController(rssService);

        Artwork a = new Artwork();
        a.setId(101L);
        a.setTitle("Fox <Art> & Fun");
        a.setDescription("No AI \"allowed\"");
        a.setPublishedAt(OffsetDateTime.now());

        String xml = ctrl.renderRss("Feed", "Desc", List.of(a));
        assertThat(xml).contains("<rss version=\"2.0\">")
                .contains("Fox &lt;Art&gt; &amp; Fun")
                .contains("No AI &quot;allowed&quot;");
    }

    @Test
    void webhookShouldRejectUnsafeUrlsAndSignWithHmacSha256() {
        assertThatThrownBy(() -> OpsWebhookService.validateSafeUrl("http://example.com/hook"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> OpsWebhookService.validateSafeUrl("https://localhost/hook"))
                .isInstanceOf(BusinessException.class);

        String sig1 = OpsWebhookService.signPayload("secret", "{\"event\":\"TEST\"}");
        String sig2 = OpsWebhookService.signPayload("secret", "{\"event\":\"TEST\"}");
        assertThat(sig1).startsWith("v1=").isEqualTo(sig2);
    }
}
