package com.fuzstar.backend.security.config;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.JwtAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.net.URI;
import java.util.List;
import java.util.Locale;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        // Mature Argon2id hashing from Spring Security
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    public CorsConfigurationSource dynamicCorsConfigurationSource(DynamicConfigService configService) {
        return request -> {
            CorsConfiguration cfg = new CorsConfiguration();
            List<String> origins = configService.getCsvList("auth.cors.allowed_origins").stream()
                    .map(o -> o.trim())
                    .filter(o -> !o.contains("*"))
                    .filter(SecurityConfig::isValidHttpOrigin)
                    .map(o -> o.toLowerCase(Locale.ROOT))
                    .distinct()
                    .toList();
            // Credentials are enabled: wildcard/pattern origins are rejected by design.
            cfg.setAllowedOrigins(origins);
            cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            cfg.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Trace-Id", "Idempotency-Key", "DPoP", "X-QR-Poll-Secret"));
            cfg.setExposedHeaders(List.of("X-Trace-Id", "X-FuzzStar-Signature", "X-FuzzStar-Signature-Alg", "DPoP-Nonce"));
            cfg.setAllowCredentials(true);
            cfg.setMaxAge(3600L);
            return cfg;
        };
    }


    private static boolean isValidHttpOrigin(String origin) {
        try {
            URI uri = URI.create(origin);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))) return false;
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) return false;
            return uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Bean
    @Order(2)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http,
                                                      JwtAuthenticationFilter jwtFilter,
                                                      CorsConfigurationSource dynamicCorsConfigurationSource) throws Exception {
        http
                .cors(cors -> cors.configurationSource(dynamicCorsConfigurationSource))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/login/otp",
                                "/api/v1/auth/login/mfa", "/api/v1/auth/passkeys/login/**",
                                "/api/v1/auth/qr/create", "/api/v1/auth/qr/*/status",
                                "/api/v1/auth/qr/*/events", "/api/v1/auth/qr/*/exchange",
                                "/api/v1/auth/otp/send", "/api/v1/auth/refresh", "/api/v1/auth/password/reset",
                                "/api/v1/auth/captcha/**",
                                "/api/v1/configs/public", "/api/v1/bootstrap",
                                "/api/v1/account/deletion/disclaimer",
                                "/api/v1/penalties/pledge-template",
                                "/robots.txt",
                                "/api/open/v1/**",
                                "/api/v1/developer/oauth2/guide",
                                "/.well-known/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                                "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/artworks/drafts",
                                "/api/v1/conventions/schedules/my-bookmarks",
                                "/api/v1/forum/drafts/**",
                                "/api/v1/forum/bookmarks/**",
                                "/api/v1/forum/me/**").authenticated()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/oembed",
                                "/api/v1/share/og/**",
                                "/api/v1/profile-showcase/**",
                                "/api/v1/memorials/*",
                                "/api/v1/memorials/*/tributes",
                                "/api/v1/memorials/*/featured",
                                "/api/v1/feed/recommendations/capabilities",
                                "/api/v1/chat/capabilities",
                                "/api/v1/kyc/capabilities",
                                "/api/v1/forum/boards/**",
                                "/api/v1/forum/topics/**",
                                "/api/v1/forum/posts/**",
                                "/api/v1/forum/polls/**",
                                "/api/v1/forum/hot",
                                "/api/v1/forum/essence",
                                "/api/v1/forum/rss",
                                "/api/v1/creators/boards/*",
                                "/api/v1/creators/fursuits/*/claimed-photos",
                                "/api/v1/verification/creators/users/*/badges",
                                "/api/v1/growth/levels",
                                "/api/v1/growth/leaderboard",
                                "/api/v1/compliance/legal/active",
                                "/api/v1/compliance/transparency-report",
                                "/api/v1/engagement/culture/**",
                                "/api/v1/engagement/curation/**",
                                "/api/v1/engagement/interactions/**",
                                "/api/v1/ecosystem/**",
                                "/api/v1/fursonas/**", "/api/v1/fursuits/**",
                                "/api/v1/artworks/**", "/api/v1/conventions/**",
                                "/api/v1/albums/**", "/api/v1/worlds/**",
                                "/api/v1/prompts/**", "/api/v1/search/**",
                                "/api/v1/creators/**", "/api/v1/taxonomy/**",
                                "/api/v1/badges/**", "/api/v1/announcements/**",
                                "/api/v1/rss/**", "/api/v1/guidelines/**",
                                "/api/v1/users/*/profile", "/api/v1/users/*/card").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasAnyRole("ADMIN", "MODERATOR")
                        .requestMatchers("/actuator/info", "/actuator/metrics", "/actuator/metrics/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
