package com.fuzstar.backend.security.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards ordering invariants in {@link SecurityConfig} so newly added private GET endpoints
 * cannot accidentally be exposed by broad wildcard {@code permitAll()} rules.
 */
class SecurityConfigRouteSafetyTest {

    private static String readSecurityConfig() throws IOException {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("src/main/java/com/fuzstar/backend/security/config/SecurityConfig.java");
            if (Files.isRegularFile(candidate)) {
                return Files.readString(candidate);
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("SecurityConfig.java not found");
    }

    @Test
    void privateGetRoutesMustBeDeclaredBeforeWildcardPermitAll() throws IOException {
        String src = readSecurityConfig();
        int authBlock = src.indexOf(".authenticated()");
        int wildcardPermitAll = src.indexOf("\"/api/v1/artworks/**\"");

        assertThat(authBlock).isPositive();
        assertThat(wildcardPermitAll).isGreaterThan(authBlock);

        String beforeWildcard = src.substring(0, wildcardPermitAll);
        assertThat(beforeWildcard)
                .contains("/api/v1/artworks/drafts")
                .contains("/api/v1/conventions/schedules/my-bookmarks")
                .contains("/api/v1/forum/drafts/**")
                .contains("/api/v1/forum/bookmarks/**")
                .contains("/api/v1/forum/me/**");
    }

    @Test
    void sensitivePrefixesMustNeverBeWildcardPermitAllAndCorsMustRejectWildcard() throws IOException {
        String src = readSecurityConfig();
        assertThat(src)
                .contains("filter(o -> !o.contains(\"*\"))")
                .contains(".requestMatchers(\"/api/v1/admin/**\").hasAnyRole(\"ADMIN\", \"MODERATOR\")")
                .contains(".requestMatchers(\"/actuator/info\", \"/actuator/metrics\", \"/actuator/metrics/**\").hasRole(\"ADMIN\")")
                .contains(".anyRequest().authenticated()");

        String permitAllSection = src.substring(src.indexOf(".authorizeHttpRequests"), src.indexOf(".requestMatchers(\"/api/v1/admin/**\")"));
        assertThat(permitAllSection)
                .doesNotContain("\"/api/v1/dm/**\"")
                .doesNotContain("\"/api/v1/chat/**\"")
                .doesNotContain("\"/api/v1/account/**\"")
                .doesNotContain("\"/api/v1/admin/**\"");
    }
}
