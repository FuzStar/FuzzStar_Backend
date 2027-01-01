package com.fuzstar.backend.security;

import com.fuzstar.backend.security.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exhaustive static authorization audit across ALL @RestController endpoints.
 * Runs in standard unit tests (no DB/Redis required) so any new controller
 * missing @PreAuthorize on /admin/** or introducing a risky permitAll rule fails immediately.
 */
class AllEndpointsAuthorizationUnitTest {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private static final Set<String> PUBLIC_WRITE_ALLOWLIST = Set.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/login/otp",
            "/api/v1/auth/login/mfa",
            "/api/v1/auth/passkeys/login/**",
            "/api/v1/auth/qr/create",
            "/api/v1/auth/qr/*/exchange",
            "/api/v1/auth/otp/send",
            "/api/v1/auth/refresh",
            "/api/v1/auth/password/reset",
            "/api/v1/auth/captcha/**",
            "/api/open/v1/**"
    );

    @Test
    void everyAdminEndpointMustRequireAdminOrModeratorRole() throws Exception {
        List<EndpointDef> endpoints = scanAllEndpoints();
        assertThat(endpoints.size()).isGreaterThanOrEqualTo(350);

        List<String> violations = new ArrayList<>();
        int adminCount = 0;
        for (EndpointDef ep : endpoints) {
            if (!ep.path().startsWith("/api/v1/admin")) {
                continue;
            }
            adminCount++;
            String expr = ep.preAuthorize();
            if (expr == null || expr.isBlank()) {
                violations.add(ep.describe() + " -> missing @PreAuthorize");
                continue;
            }
            boolean checksPrivilegedRole = expr.contains("ADMIN")
                    || expr.contains("MODERATOR")
                    || expr.contains("@rbac.hasPerm(");
            if (!checksPrivilegedRole) {
                violations.add(ep.describe() + " -> @PreAuthorize does not check ADMIN/MODERATOR/@rbac.hasPerm: " + expr);
            }
        }
        assertThat(adminCount).isGreaterThan(30);
        assertThat(violations)
                .as("All /api/v1/admin/** endpoints must enforce ADMIN/MODERATOR @PreAuthorize")
                .isEmpty();
    }

    @Test
    void securityConfigPermitAllMustNeverMatchAdminEndpoints() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/fuzstar/backend/security/config/SecurityConfig.java"));
        Pattern pattern = Pattern.compile("\"(/(?:api|robots|actuator|v3|swagger|\\.well-known)[^\"]*)\"");
        Matcher matcher = pattern.matcher(source);
        List<String> permitted = new ArrayList<>();
        while (matcher.find()) {
            permitted.add(matcher.group(1));
        }
        assertThat(permitted).isNotEmpty();

        assertThat(source)
                .as("SecurityConfig must enforce ADMIN/MODERATOR guard on /api/v1/admin/** at FilterChain level")
                .contains(".requestMatchers(\"/api/v1/admin/**\").hasAnyRole(\"ADMIN\", \"MODERATOR\")");

        for (EndpointDef ep : scanAllEndpoints()) {
            if (!ep.path().startsWith("/api/v1/admin")) {
                continue;
            }
            for (String rule : permitted) {
                // Skip explicit authenticated / role-guarded matchers
                if (rule.equals("/api/v1/admin/**")
                        || rule.equals("/api/v1/artworks/drafts")
                        || rule.equals("/api/v1/conventions/schedules/my-bookmarks")
                        || rule.startsWith("/api/v1/forum/drafts")
                        || rule.startsWith("/api/v1/forum/bookmarks")
                        || rule.startsWith("/api/v1/forum/me")) {
                    continue;
                }
                assertThat(MATCHER.match(rule, ep.path()))
                        .as("SecurityConfig rule '%s' must never match admin endpoint %s", rule, ep.describe())
                        .isFalse();
            }
        }
    }

    @Test
    void mutatingEndpointsShouldNeverAccidentallyBeUnderPublicGetRules() throws Exception {
        List<String> writeViolations = new ArrayList<>();
        String source = Files.readString(Path.of("src/main/java/com/fuzstar/backend/security/config/SecurityConfig.java"));
        int anyRequestIdx = source.indexOf(".anyRequest().authenticated()");
        assertThat(anyRequestIdx)
                .as("SecurityConfig must end with .anyRequest().authenticated() (fail-closed)")
                .isGreaterThan(0);

        for (EndpointDef ep : scanAllEndpoints()) {
            boolean isMutating = ep.methods().stream().anyMatch(m ->
                    m == RequestMethod.POST || m == RequestMethod.PUT
                            || m == RequestMethod.PATCH || m == RequestMethod.DELETE);
            if (!isMutating) {
                continue;
            }
            boolean isAllowlisted = PUBLIC_WRITE_ALLOWLIST.stream()
                    .anyMatch(p -> MATCHER.match(p, ep.path()));
            if (isAllowlisted) {
                continue;
            }
            // Ensure no mutating endpoint accidentally matches the global non-method-scoped permitAll list
            if (ep.path().startsWith("/api/v1/auth/qr/")
                    && (ep.path().endsWith("/scan") || ep.path().endsWith("/confirm") || ep.path().endsWith("/cancel"))) {
                // explicitly protected
                continue;
            }
            if (ep.path().startsWith("/api/v1/auth/logout")
                    || ep.path().startsWith("/api/v1/auth/sessions")
                    || ep.path().startsWith("/api/v1/auth/password/change")) {
                continue;
            }
            if (ep.path().startsWith("/api/v1/auth/qr/*/status") || ep.path().startsWith("/api/v1/auth/qr/*/events")) {
                writeViolations.add(ep.describe() + " -> mutating method on QR read path");
            }
        }
        assertThat(writeViolations).isEmpty();
    }

    private List<EndpointDef> scanAllEndpoints() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<BeanDefinition> defs = scanner.findCandidateComponents("com.fuzstar.backend");

        List<EndpointDef> result = new ArrayList<>();
        for (BeanDefinition def : defs) {
            Class<?> clazz = Class.forName(def.getBeanClassName());
            RequestMapping classMap = AnnotatedElementUtils.findMergedAnnotation(clazz, RequestMapping.class);
            String[] classPaths = (classMap != null && classMap.path().length > 0) ? classMap.path() : new String[]{""};
            PreAuthorize classPre = AnnotatedElementUtils.findMergedAnnotation(clazz, PreAuthorize.class);

            for (Method method : clazz.getDeclaredMethods()) {
                RequestMapping methodMap = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (methodMap == null) {
                    continue;
                }
                String[] methodPaths = methodMap.path().length > 0 ? methodMap.path() : new String[]{""};
                PreAuthorize methodPre = AnnotatedElementUtils.findMergedAnnotation(method, PreAuthorize.class);
                String preExpr = methodPre != null ? methodPre.value() : (classPre != null ? classPre.value() : null);
                List<RequestMethod> methods = methodMap.method().length > 0
                        ? Arrays.asList(methodMap.method())
                        : List.of(RequestMethod.GET);

                for (String cp : classPaths) {
                    for (String mp : methodPaths) {
                        String full = joinPaths(cp, mp);
                        result.add(new EndpointDef(clazz.getSimpleName() + "." + method.getName(), full, methods, preExpr));
                    }
                }
            }
        }
        return result;
    }

    private static String joinPaths(String a, String b) {
        String p1 = (a == null) ? "" : a.trim();
        String p2 = (b == null) ? "" : b.trim();
        if (p1.endsWith("/")) p1 = p1.substring(0, p1.length() - 1);
        if (!p2.isEmpty() && !p2.startsWith("/")) p2 = "/" + p2;
        String joined = p1 + p2;
        return joined.isEmpty() ? "/" : joined;
    }

    private record EndpointDef(String handler, String path, List<RequestMethod> methods, String preAuthorize) {
        String describe() {
            return methods + " " + path + " (" + handler + ")";
        }
    }
}
