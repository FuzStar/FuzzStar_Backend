package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.mfa.MfaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.InviteCodeMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class AuthService {

    private static final DefaultRedisScript<String> CONSUME_MFA_CHALLENGE = new DefaultRedisScript<>(
            "local v = redis.call('GET', KEYS[1]); if v then redis.call('DEL', KEYS[1]); end; return v or ''",
            String.class);

    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final InviteCodeMapper inviteCodeMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final RefreshTokenService refreshTokenService;
    private final EmailOtpService emailOtpService;
    private final DynamicConfigService configService;
    private final AuthStateCache authStateCache;
    private final AuditLogService auditService;
    private static final ThreadLocal<String> DPOP_JKT_CTX = new ThreadLocal<>();
    private final String dummyPasswordHash;
    @Autowired(required = false)
    private NewDeviceAlertService newDeviceAlertService;
    @Autowired(required = false)
    private AccountLockoutService accountLockoutService;
    private final MfaService mfaService;
    @Autowired(required = false)
    private PasswordPolicyService passwordPolicyService;
    @Autowired(required = false)
    private StringRedisTemplate redis;

    public AuthService(UserMapper userMapper,
                       UserPrivacySettingMapper privacyMapper,
                       InviteCodeMapper inviteCodeMapper,
                       PasswordEncoder passwordEncoder,
                       JwtTokenService jwtTokenService,
                       RefreshTokenService refreshTokenService,
                       EmailOtpService emailOtpService,
                       DynamicConfigService configService,
                       AuthStateCache authStateCache,
                       AuditLogService auditService,
                       MfaService mfaService) {
        this.userMapper = userMapper;
        this.privacyMapper = privacyMapper;
        this.inviteCodeMapper = inviteCodeMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.refreshTokenService = refreshTokenService;
        this.emailOtpService = emailOtpService;
        this.configService = configService;
        this.authStateCache = authStateCache;
        this.auditService = auditService;
        this.mfaService = mfaService;
        // Constant-work dummy hash for unknown users, eliminates login timing/username enumeration.
        this.dummyPasswordHash = passwordEncoder.encode("fuzzstar-dummy-password-timing-equalizer");
    }

    @Transactional
    public TokenPairResponse register(String username, String nickname, String email,
                                      String password, String otpCode, String inviteCode, String userAgent) {
        if (!configService.getBoolean("feature.registration.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Registration is currently disabled");
        }
        int minLen = configService.getInt("auth.password.min_length");
        int maxLen = configService.getInt("auth.password.max_length");
        if (password.length() < minLen || password.length() > maxLen) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Password length must be between " + minLen + " and " + maxLen);
        }
        if (configService.getBoolean("feature.registration.invite_only")) {
            if (inviteCode == null || inviteCode.isBlank()) {
                throw new BusinessException(ErrorCode.INVITE_CODE_REQUIRED);
            }
            if (inviteCodeMapper.tryConsume(inviteCode.trim()) != 1) {
                throw new BusinessException(ErrorCode.INVITE_CODE_INVALID);
            }
        }
        String normalizedEmail = email.trim().toLowerCase();
        if (passwordPolicyService != null) {
            passwordPolicyService.validateNewPassword(null, username.trim(), normalizedEmail, password);
        }
        emailOtpService.verifyAndConsume(normalizedEmail, "REGISTER", otpCode);

        if (userMapper.findByEmailActive(normalizedEmail) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Email already registered");
        }
        String cleanUsername = username.trim();
        if (userMapper.findByUsernameActive(cleanUsername) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Username already taken");
        }

        User user = new User();
        user.setUsername(cleanUsername);
        user.setNickname(nickname == null || nickname.isBlank() ? cleanUsername : nickname.trim());
        user.setEmail(normalizedEmail);
        user.setEmailVerified(true);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setBio("");
        user.setPronouns("");
        user.setRegion("");
        user.setCreatorRoles(List.of());
        user.setCreatorStatusBadge("NONE");
        user.setCreatorDirectoryListed(false);
        user.setInterestTags(List.of());
        user.setShowBirthday(false);
        user.setExternalLinks("[]");
        user.setStatus("ACTIVE");
        user.setSecurityVersion(1);
        user.setRole("USER");
        OffsetDateTime now = OffsetDateTime.now();
        user.setLastLoginAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userMapper.insert(user);
        if (passwordPolicyService != null) {
            passwordPolicyService.recordPasswordHash(user.getId(), user.getPasswordHash());
        }

        UserPrivacySetting privacy = new UserPrivacySetting();
        privacy.setUserId(user.getId());
        privacy.setProfileVisibility("PUBLIC");
        privacy.setCommentPermission("EVERYONE");
        privacy.setFursonaTagApproval("REQUIRE_APPROVAL");
        privacy.setDefaultWatermarkOn(true);
        privacy.setUpdatedAt(OffsetDateTime.now());
        privacyMapper.insert(privacy);

        auditService.record(user.getId(), "USER_REGISTER", "USER", String.valueOf(user.getId()),
                Map.of("username", user.getUsername()));
        return issuePair(user, userAgent);
    }

    public TokenPairResponse loginWithPassword(String identifier, String password, String userAgent) {
        String normalizedIdentifier = identifier == null ? "" : identifier.trim();
        if (accountLockoutService != null) {
            accountLockoutService.assertNotLocked(normalizedIdentifier);
        }
        User user = normalizedIdentifier.contains("@")
                ? userMapper.findByEmailActive(normalizedIdentifier.toLowerCase())
                : userMapper.findByUsernameActive(normalizedIdentifier);
        String hashToCheck = (user != null && user.getPasswordHash() != null) ? user.getPasswordHash() : dummyPasswordHash;
        boolean passwordMatches = passwordEncoder.matches(password == null ? "" : password, hashToCheck);
        if (user == null || user.getPasswordHash() == null || !passwordMatches) {
            if (accountLockoutService != null) {
                accountLockoutService.recordFailure(normalizedIdentifier);
            }
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        if ("DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        if (accountLockoutService != null) {
            accountLockoutService.clearFailures(normalizedIdentifier);
        }
        TokenPairResponse mfaChallenge = maybeCreateMfaChallenge(user);
        if (mfaChallenge != null) {
            return mfaChallenge;
        }
        user.setLastLoginAt(OffsetDateTime.now());
        userMapper.updateById(user);
        auditService.record(user.getId(), "LOGIN_PASSWORD", "USER", String.valueOf(user.getId()), Map.of());
        return issuePair(user, userAgent);
    }

    public TokenPairResponse completeMfaLogin(String challengeToken, String code, String userAgent) {
        if (redis == null || mfaService == null || challengeToken == null || challengeToken.isBlank()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid MFA challenge");
        }
        String key = "fs:mfa:chal:" + HashUtils.sha256Hex(challengeToken.trim());
        String uidStr;
        try {
            uidStr = redis.execute(CONSUME_MFA_CHALLENGE, List.of(key));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "MFA challenge expired or invalid");
        }
        if (uidStr == null || uidStr.isBlank()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "MFA challenge expired or invalid");
        }
        Long userId;
        try {
            userId = Long.parseLong(uidStr.trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "MFA challenge expired or invalid");
        }
        if (!mfaService.verifyLoginCode(userId, code)) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid TOTP or recovery code");
        }
        User user = userMapper.selectById(userId);
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        user.setLastLoginAt(OffsetDateTime.now());
        userMapper.updateById(user);
        auditService.record(user.getId(), "LOGIN_MFA", "USER", String.valueOf(user.getId()), Map.of());
        return issuePair(user, userAgent);
    }

    public TokenPairResponse loginWithOtp(String email, String otpCode, String userAgent) {
        String normalizedEmail = email.trim().toLowerCase();
        emailOtpService.verifyAndConsume(normalizedEmail, "LOGIN", otpCode);
        User user = userMapper.findByEmailActive(normalizedEmail);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Account not found");
        }
        if ("DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        TokenPairResponse mfaChallenge = maybeCreateMfaChallenge(user);
        if (mfaChallenge != null) {
            return mfaChallenge;
        }
        user.setLastLoginAt(OffsetDateTime.now());
        userMapper.updateById(user);
        auditService.record(user.getId(), "LOGIN_OTP", "USER", String.valueOf(user.getId()), Map.of());
        return issuePair(user, userAgent);
    }

    public TokenPairResponse refresh(String rawRefreshToken, String userAgent) {
        return refresh(rawRefreshToken, userAgent, null);
    }

    public TokenPairResponse refresh(String rawRefreshToken, String userAgent, String dpopJkt) {
        String deviceHash = HashUtils.sha256Hex(userAgent == null ? "" : userAgent);
        RefreshTokenService.RotationResult result = (dpopJkt == null || dpopJkt.isBlank())
                ? refreshTokenService.rotate(rawRefreshToken, deviceHash)
                : refreshTokenService.rotate(rawRefreshToken, deviceHash, dpopJkt);
        User user = userMapper.selectById(result.userId());
        if (user == null || user.getDeletedAt() != null || "DELETED".equals(user.getStatus())) {
            refreshTokenService.revokeAllForUser(result.userId());
            authStateCache.evictUser(result.userId());
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            refreshTokenService.revokeAllForUser(result.userId());
            authStateCache.evictUser(result.userId());
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        if ("PENDING_DELETION".equals(user.getStatus())) {
            refreshTokenService.revokeAllForUser(result.userId());
            authStateCache.evictUser(result.userId());
            throw new BusinessException(ErrorCode.ACCOUNT_PENDING_DELETION);
        }
        JwtTokenService.IssuedAccessToken access = (dpopJkt == null || dpopJkt.isBlank())
                ? jwtTokenService.issueAccessToken(user)
                : jwtTokenService.issueAccessToken(user, dpopJkt);
        return new TokenPairResponse(
                access.token(),
                access.expiresAt(),
                result.refreshToken().token(),
                result.refreshToken().expiresAt(),
                result.refreshToken().familyId(),
                user.getId(),
                user.getUsername(),
                user.getRole(),
                user.getStatus()
        );
    }

    public void logout(AuthPrincipal principal, String refreshToken, boolean allDevices) {
        if (allDevices) {
            userMapper.incrementSecurityVersion(principal.userId());
            refreshTokenService.revokeAllForUser(principal.userId());
            authStateCache.evictUser(principal.userId());
        } else {
            long ttl = configService.getLong("auth.jwt.access_ttl_seconds");
            jwtTokenService.revokeJti(principal.jti(), Duration.ofSeconds(ttl));
            if (refreshToken != null && !refreshToken.isBlank()) {
                try {
                    refreshTokenService.revokeByRawToken(principal.userId(), refreshToken);
                } catch (BusinessException ignored) {
                    // Best-effort family cleanup
                }
            }
        }
        auditService.record(principal.userId(), "LOGOUT", "USER", String.valueOf(principal.userId()),
                Map.of("allDevices", allDevices));
    }

    public List<String> listActiveSessions(Long userId) {
        return refreshTokenService.listActiveFamilies(userId);
    }

    public void revokeSession(Long userId, String familyId) {
        refreshTokenService.revokeFamilyForUser(userId, familyId);
        auditService.record(userId, "SESSION_REVOKED", "SESSION", familyId, Map.of());
    }

    private TokenPairResponse maybeCreateMfaChallenge(User user) {
        if (mfaService != null && redis != null && mfaService.isTotpEnabled(user.getId())) {
            int chalTtl = configService.getInt("auth.mfa.challenge_ttl_seconds");
            if (chalTtl <= 0) chalTtl = 300;
            String rawChallenge = HashUtils.randomToken(32);
            redis.opsForValue().set("fs:mfa:chal:" + HashUtils.sha256Hex(rawChallenge),
                    String.valueOf(user.getId()), Duration.ofSeconds(chalTtl));
            return TokenPairResponse.mfaChallenge(rawChallenge, user);
        }
        return null;
    }

    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = userMapper.selectById(userId);
        if (user == null || user.getPasswordHash() == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Current password is incorrect");
        }
        validatePasswordLength(newPassword);
        if (passwordPolicyService != null) {
            passwordPolicyService.validateNewPassword(userId, user.getUsername(), user.getEmail(), newPassword);
        }
        String newHash = passwordEncoder.encode(newPassword);
        user.setPasswordHash(newHash);
        user.setSecurityVersion(user.getSecurityVersion() + 1);
        user.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(user);
        if (passwordPolicyService != null) {
            passwordPolicyService.recordPasswordHash(userId, newHash);
        }
        refreshTokenService.revokeAllForUser(userId);
        authStateCache.evictUser(userId);
    }

    @Transactional
    public void resetPasswordByOtp(String email, String otpCode, String newPassword) {
        validatePasswordLength(newPassword);
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase();
        emailOtpService.verifyAndConsume(normalizedEmail, "PASSWORD_RESET", otpCode);
        User user = userMapper.findByEmailActive(normalizedEmail);
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Account not found");
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        if (passwordPolicyService != null) {
            passwordPolicyService.validateNewPassword(user.getId(), user.getUsername(), user.getEmail(), newPassword);
        }
        String newHash = passwordEncoder.encode(newPassword);
        user.setPasswordHash(newHash);
        user.setSecurityVersion(user.getSecurityVersion() + 1);
        user.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(user);
        if (passwordPolicyService != null) {
            passwordPolicyService.recordPasswordHash(user.getId(), newHash);
        }
        refreshTokenService.revokeAllForUser(user.getId());
        authStateCache.evictUser(user.getId());
    }

    private void validatePasswordLength(String password) {
        int minLen = configService.getInt("auth.password.min_length");
        int maxLen = configService.getInt("auth.password.max_length");
        if (password.length() < minLen || password.length() > maxLen) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Password length must be between " + minLen + " and " + maxLen);
        }
    }

    public TokenPairResponse withDpop(String dpopJkt, java.util.function.Supplier<TokenPairResponse> action) {
        if (dpopJkt == null || dpopJkt.isBlank()) {
            return action.get();
        }
        String prev = DPOP_JKT_CTX.get();
        DPOP_JKT_CTX.set(dpopJkt.trim());
        try {
            return action.get();
        } finally {
            if (prev == null) {
                DPOP_JKT_CTX.remove();
            } else {
                DPOP_JKT_CTX.set(prev);
            }
        }
    }

    public TokenPairResponse issueLoginPairForUser(User user, String userAgent, String auditAction) {
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        if ("DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        if ("PENDING_DELETION".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_PENDING_DELETION);
        }
        user.setLastLoginAt(OffsetDateTime.now());
        userMapper.updateById(user);
        auditService.record(user.getId(), auditAction, "USER", String.valueOf(user.getId()), Map.of());
        return issuePair(user, userAgent);
    }

    private TokenPairResponse issuePair(User user, String userAgent) {
        String dpopJkt = DPOP_JKT_CTX.get();
        String deviceHash = HashUtils.sha256Hex(userAgent == null ? "" : userAgent);
        JwtTokenService.IssuedAccessToken access = (dpopJkt == null || dpopJkt.isBlank())
                ? jwtTokenService.issueAccessToken(user)
                : jwtTokenService.issueAccessToken(user, dpopJkt);
        RefreshTokenService.IssuedRefreshToken refresh = (dpopJkt == null || dpopJkt.isBlank())
                ? refreshTokenService.issueNewFamily(user.getId(), deviceHash, userAgent)
                : refreshTokenService.issueNewFamily(user.getId(), deviceHash, userAgent, dpopJkt);
        if (newDeviceAlertService != null) {
            newDeviceAlertService.checkAndAlert(user, deviceHash, userAgent);
        }
        return new TokenPairResponse(
                access.token(),
                access.expiresAt(),
                refresh.token(),
                refresh.expiresAt(),
                refresh.familyId(),
                user.getId(),
                user.getUsername(),
                user.getRole(),
                user.getStatus()
        );
    }

    public record TokenPairResponse(
            String accessToken,
            Instant accessTokenExpiresAt,
            String refreshToken,
            Instant refreshTokenExpiresAt,
            String sessionFamilyId,
            Long userId,
            String username,
            String role,
            String accountStatus,
            boolean mfaRequired,
            String mfaChallengeToken
    ) {
        public TokenPairResponse(String accessToken, Instant accessTokenExpiresAt,
                                 String refreshToken, Instant refreshTokenExpiresAt,
                                 String sessionFamilyId, Long userId, String username,
                                 String role, String accountStatus) {
            this(accessToken, accessTokenExpiresAt, refreshToken, refreshTokenExpiresAt,
                    sessionFamilyId, userId, username, role, accountStatus, false, null);
        }

        public static TokenPairResponse mfaChallenge(String challengeToken, User user) {
            return new TokenPairResponse(null, null, null, null, null,
                    user.getId(), user.getUsername(), user.getRole(), user.getStatus(), true, challengeToken);
        }
    }
}
