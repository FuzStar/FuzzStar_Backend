package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.config.SecurityProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateServiceTest {

    @Test
    void shouldRenderBrandedHtmlForEveryOtpPurposeWithPlainTextAlternative() {
        SecurityProperties props = new SecurityProperties();
        props.setPublicUrl("https://fuzzstar.org/?a=1&b=2");
        EmailTemplateService service = new EmailTemplateService(props);
        for (String purpose : List.of("REGISTER", "LOGIN", "DELETE_ACCOUNT", "UNBAN_VERIFY", "PASSWORD_RESET", "UNKNOWN")) {
            EmailTemplateService.RenderedEmail email = service.renderOtp(purpose, "123456", 300);
            assertThat(email.subject()).contains("星绒社区");
            assertThat(email.html()).contains("<!doctype html>", "#f5f2ea", "#d97757", "#141413",
                    "123456", "width=\"100%\"", "验证码 5 分钟内有效");
            assertThat(email.html()).doesNotContain("100%%");
            assertThat(email.html()).contains("https://fuzzstar.org/?a=1&amp;b=2");
            assertThat(email.plainText()).contains("123456", "5 分钟");
        }
    }

    @Test
    void shouldEscapeHtmlInjectionInCodeAndUrl() {
        SecurityProperties props = new SecurityProperties();
        props.setPublicUrl("https://evil.test/\" onclick=\"x");
        EmailTemplateService service = new EmailTemplateService(props);
        EmailTemplateService.RenderedEmail email = service.renderOtp("LOGIN", "<script>alert(1)</script>", 60);
        assertThat(email.html()).doesNotContain("<script>");
        assertThat(email.html()).contains("&lt;script&gt;alert(1)&lt;/script&gt;");
        assertThat(email.html()).doesNotContain("onclick=\"x");
    }

    @Test
    void escapeShouldHandleNullAndAllSpecialCharacters() {
        assertThat(EmailTemplateService.escape(null)).isEmpty();
        assertThat(EmailTemplateService.escape("<>&\"'")).isEqualTo("&lt;&gt;&amp;&quot;&#39;");
    }
}
