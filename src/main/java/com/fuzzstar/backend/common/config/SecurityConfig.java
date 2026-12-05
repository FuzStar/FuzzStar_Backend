package com.fuzzstar.backend.common.config;

import com.fuzzstar.backend.common.web.BanEnforcementFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 业务请求链：自有 API 走 Bearer JWT，认证接口公开，其余默认要求登录。
 * CSRF 仅对使用 Cookie 会话的浏览器路径生效，/auth 与 /api 为无状态令牌请求。
 * 令牌解析后紧跟封禁拦截过滤器，保证已签发令牌在封禁后即时失效。
 */
@Configuration
public class SecurityConfig {

    @Bean
    @Order(2)
    public SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http,
                                                          BanEnforcementFilter banFilter) throws Exception {
        http
                .csrf(csrf -> csrf.ignoringRequestMatchers("/auth/**", "/api/**"))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/auth/**", "/login", "/error").permitAll()
                        // 图片文件公开可读，上传与删除仍走鉴权
                        .requestMatchers("/media/**").permitAll()
                        .anyRequest().authenticated())
                .formLogin(Customizer.withDefaults())
                .oauth2ResourceServer(resource -> resource.jwt(Customizer.withDefaults()))
                .addFilterAfter(banFilter, BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
