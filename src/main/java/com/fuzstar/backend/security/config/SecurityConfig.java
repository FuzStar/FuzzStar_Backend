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

import java.util.List;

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
            List<String> origins = configService.getCsvList("auth.cors.allowed_origins");
            cfg.setAllowedOriginPatterns(origins.isEmpty() ? List.of() : origins);
            cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            cfg.setAllowedHeaders(List.of("*"));
            cfg.setExposedHeaders(List.of("X-Trace-Id"));
            cfg.setAllowCredentials(true);
            cfg.setMaxAge(3600L);
            return cfg;
        };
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
                                "/api/v1/auth/otp/send", "/api/v1/auth/refresh", "/api/v1/auth/password/reset",
                                "/api/v1/configs/public",
                                "/api/v1/account/deletion/disclaimer",
                                "/api/v1/penalties/pledge-template",
                                "/.well-known/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                                "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/fursonas/**", "/api/v1/fursuits/**",
                                "/api/v1/artworks/**", "/api/v1/conventions/**",
                                "/api/v1/albums/**", "/api/v1/worlds/**",
                                "/api/v1/prompts/**", "/api/v1/search/**",
                                "/api/v1/users/*/profile", "/api/v1/users/*/card").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
