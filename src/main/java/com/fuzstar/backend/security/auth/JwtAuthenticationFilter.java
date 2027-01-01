package com.fuzstar.backend.security.auth;

import tools.jackson.databind.json.JsonMapper;
import com.fuzstar.backend.common.cache.AuthStateCache;
import org.springframework.beans.factory.annotation.Autowired;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import com.fuzstar.backend.security.dpop.DpopProofService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenService jwtTokenService;
    private final UserMapper userMapper;
    private final PenaltyGuardService penaltyGuardService;
    private final JsonMapper jsonMapper;
    private final AuthStateCache authStateCache;
    private final DpopProofService dpopProofService;

    public JwtAuthenticationFilter(JwtTokenService jwtTokenService,
                                   UserMapper userMapper,
                                   PenaltyGuardService penaltyGuardService,
                                   JsonMapper jsonMapper,
                                   AuthStateCache authStateCache,
                                   DpopProofService dpopProofService) {
        this.jwtTokenService = jwtTokenService;
        this.userMapper = userMapper;
        this.penaltyGuardService = penaltyGuardService;
        this.jsonMapper = jsonMapper;
        this.authStateCache = authStateCache;
        this.dpopProofService = dpopProofService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null) {
            filterChain.doFilter(request, response);
            return;
        }
        boolean usedDpopScheme;
        String token;
        if (header.startsWith("Bearer ")) {
            usedDpopScheme = false;
            token = header.substring(7).trim();
        } else if (header.startsWith("DPoP ")) {
            usedDpopScheme = true;
            token = header.substring(5).trim();
        } else {
            filterChain.doFilter(request, response);
            return;
        }
        try {
            JwtTokenService.VerifiedAccessToken verified = jwtTokenService.verifyAccessTokenWithCnf(token);
            AuthPrincipal principal = verified.principal();
            if (dpopProofService != null) {
                String mode = dpopProofService.resolveMode();
                String boundJkt = verified.dpopJkt();
                if (boundJkt != null && !boundJkt.isBlank()) {
                    String proofHeader = request.getHeader("DPoP");
                    String actualJkt = dpopProofService.verifyProofAndExtractJkt(
                            proofHeader, request.getMethod(), request.getRequestURI(), token);
                    if (!boundJkt.equals(actualJkt)) {
                        throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP key thumbprint mismatch");
                    }
                } else {
                    if (usedDpopScheme) {
                        throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP scheme requires a sender-constrained token");
                    }
                    if ("REQUIRED".equalsIgnoreCase(mode)) {
                        throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP sender-constrained token is required");
                    }
                }
            }
            User user = authStateCache != null
                    ? authStateCache.getUser(principal.userId(), () -> userMapper.selectById(principal.userId()))
                    : userMapper.selectById(principal.userId());
            if (user == null || user.getDeletedAt() != null || "DELETED".equals(user.getStatus())) {
                writeError(response, ErrorCode.ACCOUNT_DELETED);
                return;
            }
            if (!java.util.Objects.equals(user.getSecurityVersion(), principal.securityVersion())) {
                writeError(response, ErrorCode.TOKEN_INVALID, "Session invalidated by security version change");
                return;
            }
            String uri = request.getRequestURI();
            // Allow self-service penalty/appeal/pledge/deletion-cancel endpoints even if restricted/banned
            boolean isSelfServiceRecovery = uri.startsWith("/api/v1/penalties")
                    || uri.startsWith("/api/v1/account/deletion")
                    || uri.startsWith("/api/v1/auth/logout");

            if ("MEMORIALIZED".equals(user.getStatus())) {
                writeError(response, ErrorCode.ACCOUNT_MEMORIALIZED);
                return;
            }
            if ("PENDING_DELETION".equals(user.getStatus()) && !isSelfServiceRecovery) {
                writeError(response, ErrorCode.ACCOUNT_PENDING_DELETION);
                return;
            }
            if (!isSelfServiceRecovery && penaltyGuardService.isBanned(user.getId())) {
                writeError(response, ErrorCode.ACCOUNT_BANNED);
                return;
            }

            List<SimpleGrantedAuthority> authorities = principal.authorities().stream()
                    .map(SimpleGrantedAuthority::new)
                    .toList();
            UsernamePasswordAuthenticationToken auth =
                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
            SecurityContextHolder.getContext().setAuthentication(auth);
        } catch (BusinessException ex) {
            writeError(response, ex.getErrorCode(), ex.getMessage());
            return;
        }
        filterChain.doFilter(request, response);
    }

    private void writeError(HttpServletResponse response, ErrorCode code) throws IOException {
        writeError(response, code, code.getDefaultMessage());
    }

    private void writeError(HttpServletResponse response, ErrorCode code, String msg) throws IOException {
        response.setStatus(code.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        jsonMapper.writeValue(response.getWriter(), ApiResponse.error(code, msg));
    }
}
