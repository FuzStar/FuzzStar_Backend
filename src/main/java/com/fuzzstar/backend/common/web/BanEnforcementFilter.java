package com.fuzzstar.backend.common.web;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.service.UserStatusCache;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 访问令牌封禁拦截：JWT 是无状态的，签发后最长 2h 内天然有效；
 * 封禁靠本过滤器在每次携带令牌的请求上实时校验账号状态（60s 短缓存）
 * 兜住这个空窗。与 refresh 吊销、refresh 端点校验共同构成封禁三道闸。
 */
@Component
public class BanEnforcementFilter extends OncePerRequestFilter {

    private final UserStatusCache statusCache;
    private final ObjectMapper objectMapper;

    public BanEnforcementFilter(UserStatusCache statusCache, ObjectMapper objectMapper) {
        this.statusCache = statusCache;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && auth.getPrincipal() instanceof Jwt jwt) {
            try {
                long userId = Long.parseLong(jwt.getSubject());
                if (statusCache.isBanned(userId)) {
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    response.getWriter().write(objectMapper.writeValueAsString(
                            ApiResult.fail(ErrorCode.ACCOUNT_BANNED)));
                    return;
                }
            } catch (NumberFormatException ignored) {
                // subject 不是合法雪花 ID（理论不会发生），放行交由后续逻辑处理
            }
        }
        chain.doFilter(request, response);
    }
}
