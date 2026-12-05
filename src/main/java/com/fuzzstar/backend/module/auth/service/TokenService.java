package com.fuzzstar.backend.module.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.FuzzstarProperties;
import com.fuzzstar.backend.module.auth.entity.RefreshTokenEntity;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.RefreshTokenMapper;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.jwk.source.JWKSource;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;

/**
 * 自有 API 的令牌体系：RS256 访问令牌 + 落库的透明刷新令牌（一次性轮换）。
 * 签名密钥与 OIDC 共用，见 JwkConfig。
 */
@Service
public class TokenService {

    private final JwtEncoder jwtEncoder;
    private final RefreshTokenMapper refreshTokenMapper;
    private final UserService userService;
    private final FuzzstarProperties props;
    private final AccessControl accessControl;
    private final SecureRandom random = new SecureRandom();

    public TokenService(JWKSource<SecurityContext> jwkSource,
                        RefreshTokenMapper refreshTokenMapper,
                        UserService userService,
                        FuzzstarProperties props,
                        AccessControl accessControl) {
        this.jwtEncoder = new NimbusJwtEncoder(jwkSource);
        this.refreshTokenMapper = refreshTokenMapper;
        this.userService = userService;
        this.props = props;
        this.accessControl = accessControl;
    }

    public record AuthTokens(String accessToken, String refreshToken, long expiresIn) {
    }

    public AuthTokens issueTokens(UserEntity user) {
        FuzzstarProperties.Security conf = requireConf();
        String accessToken = issueAccess(user, conf.accessTokenTtl());
        String refreshToken = persistRefreshToken(user.getId(), conf.refreshTokenTtl());
        return new AuthTokens(accessToken, refreshToken, conf.accessTokenTtl().toSeconds());
    }

    /**
     * 刷新并轮换：旧刷新令牌立即作废，签发新的一对令牌。
     */
    public AuthTokens refresh(String refreshToken) {
        FuzzstarProperties.Security conf = requireConf();
        RefreshTokenEntity row = refreshTokenMapper.selectOne(
                Wrappers.<RefreshTokenEntity>lambdaQuery()
                        .eq(RefreshTokenEntity::getTokenHash, VerifyCodeService.sha256Hex(refreshToken)));
        if (row == null || LocalDateTime.now().isAfter(row.getExpiresAt())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "刷新令牌无效或已过期");
        }
        UserEntity user = userService.getById(row.getUserId());
        if (user == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "刷新令牌无效或已过期");
        }
        // 封禁即时生效的第二道闸：账号被封禁后即使刷新令牌未被吊销也无法续签
        userService.requireActive(user);

        refreshTokenMapper.deleteById(row.getId());
        String accessToken = issueAccess(user, conf.accessTokenTtl());
        String newRefresh = persistRefreshToken(user.getId(), conf.refreshTokenTtl());
        return new AuthTokens(accessToken, newRefresh, conf.accessTokenTtl().toSeconds());
    }

    public void revoke(String refreshToken) {
        refreshTokenMapper.delete(Wrappers.<RefreshTokenEntity>lambdaQuery()
                .eq(RefreshTokenEntity::getTokenHash, VerifyCodeService.sha256Hex(refreshToken)));
    }

    /** 吊销某用户全部刷新令牌：封禁/解封等风控操作时调用 */
    public void revokeAllForUser(long userId) {
        refreshTokenMapper.delete(Wrappers.<RefreshTokenEntity>lambdaQuery()
                .eq(RefreshTokenEntity::getUserId, userId));
    }

    private String issueAccess(UserEntity user, Duration ttl) {
        java.time.Instant now = java.time.Instant.now();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .subject(String.valueOf(user.getId()))
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .claim("username", user.getUsername())
                // 角色随令牌下发，全局角色形如 admin，作用域角色形如 moderator@1:版区id
                .claim("roles", accessControl.rolesOf(user.getId()));
        String issuer = props.oidc() == null ? null : props.oidc().issuer();
        if (StringUtils.hasText(issuer)) {
            claims.issuer(issuer);
        }
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    private String persistRefreshToken(long userId, Duration ttl) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshTokenEntity row = new RefreshTokenEntity();
        row.setUserId(userId);
        row.setTokenHash(VerifyCodeService.sha256Hex(raw));
        row.setExpiresAt(LocalDateTime.now().plus(ttl));
        refreshTokenMapper.insert(row);
        return raw;
    }

    private FuzzstarProperties.Security requireConf() {
        FuzzstarProperties.Security conf = props.security();
        if (conf == null || conf.accessTokenTtl() == null || conf.refreshTokenTtl() == null) {
            throw new IllegalStateException("fuzstar.security 令牌配置缺失");
        }
        return conf;
    }
}
