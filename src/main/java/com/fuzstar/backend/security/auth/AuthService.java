package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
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

@Service
public class AuthService {

    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final InviteCodeMapper inviteCodeMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final RefreshTokenService refreshTokenService;
    private final EmailOtpService emailOtpService;
    private final DynamicConfigService configService;

    public AuthService(UserMapper userMapper,
                       UserPrivacySettingMapper privacyMapper,
                       InviteCodeMapper inviteCodeMapper,
                       PasswordEncoder passwordEncoder,
                       JwtTokenService jwtTokenService,
                       RefreshTokenService refreshTokenService,
                       EmailOtpService emailOtpService,
                       DynamicConfigService configService) {
        this.userMapper = userMapper;
        this.privacyMapper = privacyMapper;
        this.inviteCodeMapper = inviteCodeMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.refreshTokenService = refreshTokenService;
        this.emailOtpService = emailOtpService;
        this.configService = configService;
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
        emailOtpService.verifyAndConsume(email, "REGISTER", otpCode);

        if (userMapper.findByEmailActive(email) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Email already registered");
        }
        if (userMapper.findByUsernameActive(username) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Username already taken");
        }

        User user = new User();
        user.setUsername(username.trim());
        user.setNickname(nickname == null || nickname.isBlank() ? username.trim() : nickname.trim());
        user.setEmail(email.trim().toLowerCase());
        user.setEmailVerified(true);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setBio("");
        user.setPronouns("");
        user.setRegion("");
        user.setCreatorRoles(List.of());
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

        UserPrivacySetting privacy = new UserPrivacySetting();
        privacy.setUserId(user.getId());
        privacy.setProfileVisibility("PUBLIC");
        privacy.setCommentPermission("EVERYONE");
        privacy.setFursonaTagApproval("REQUIRE_APPROVAL");
        privacy.setDefaultWatermarkOn(true);
        privacy.setUpdatedAt(OffsetDateTime.now());
        privacyMapper.insert(privacy);

        return issuePair(user, userAgent);
    }

    public TokenPairResponse loginWithPassword(String identifier, String password, String userAgent) {
        User user = identifier.contains("@")
                ? userMapper.findByEmailActive(identifier)
                : userMapper.findByUsernameActive(identifier);
        if (user == null || user.getPasswordHash() == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        if ("DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        user.setLastLoginAt(OffsetDateTime.now());
        userMapper.updateById(user);
        return issuePair(user, userAgent);
    }

    public TokenPairResponse loginWithOtp(String email, String otpCode, String userAgent) {
        emailOtpService.verifyAndConsume(email, "LOGIN", otpCode);
        User user = userMapper.findByEmailActive(email);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Account not found");
        }
        if ("DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        user.setLastLoginAt(OffsetDateTime.now());
        userMapper.updateById(user);
        return issuePair(user, userAgent);
    }

    public TokenPairResponse refresh(String rawRefreshToken, String userAgent) {
        String deviceHash = HashUtils.sha256Hex(userAgent == null ? "" : userAgent);
        RefreshTokenService.RotationResult result = refreshTokenService.rotate(rawRefreshToken, deviceHash);
        User user = userMapper.selectById(result.userId());
        if (user == null || user.getDeletedAt() != null || "DELETED".equals(user.getStatus())) {
            refreshTokenService.revokeAllForUser(result.userId());
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        JwtTokenService.IssuedAccessToken access = jwtTokenService.issueAccessToken(user);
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
        } else {
            long ttl = configService.getLong("auth.jwt.access_ttl_seconds");
            jwtTokenService.revokeJti(principal.jti(), Duration.ofSeconds(ttl));
            if (refreshToken != null && !refreshToken.isBlank()) {
                try {
                    RefreshTokenService.RotationResult r = refreshTokenService.rotate(refreshToken, "");
                    refreshTokenService.revokeFamily(principal.userId(), r.refreshToken().familyId());
                } catch (BusinessException ignored) {
                    // Best-effort family cleanup
                }
            }
        }
    }

    public List<String> listActiveSessions(Long userId) {
        return refreshTokenService.listActiveFamilies(userId);
    }

    public void revokeSession(Long userId, String familyId) {
        refreshTokenService.revokeFamily(userId, familyId);
    }

    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = userMapper.selectById(userId);
        if (user == null || user.getPasswordHash() == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Current password is incorrect");
        }
        validatePasswordLength(newPassword);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setSecurityVersion(user.getSecurityVersion() + 1);
        user.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(user);
        refreshTokenService.revokeAllForUser(userId);
    }

    @Transactional
    public void resetPasswordByOtp(String email, String otpCode, String newPassword) {
        validatePasswordLength(newPassword);
        emailOtpService.verifyAndConsume(email, "PASSWORD_RESET", otpCode);
        User user = userMapper.findByEmailActive(email);
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Account not found");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setSecurityVersion(user.getSecurityVersion() + 1);
        user.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(user);
        refreshTokenService.revokeAllForUser(user.getId());
    }

    private void validatePasswordLength(String password) {
        int minLen = configService.getInt("auth.password.min_length");
        int maxLen = configService.getInt("auth.password.max_length");
        if (password.length() < minLen || password.length() > maxLen) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Password length must be between " + minLen + " and " + maxLen);
        }
    }

    private TokenPairResponse issuePair(User user, String userAgent) {
        String deviceHash = HashUtils.sha256Hex(userAgent == null ? "" : userAgent);
        JwtTokenService.IssuedAccessToken access = jwtTokenService.issueAccessToken(user);
        RefreshTokenService.IssuedRefreshToken refresh = refreshTokenService.issueNewFamily(user.getId(), deviceHash, userAgent);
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
            String accountStatus
    ) {}
}
