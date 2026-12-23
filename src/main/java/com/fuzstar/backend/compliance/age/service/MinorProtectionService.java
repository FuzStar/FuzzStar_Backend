package com.fuzstar.backend.compliance.age.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.age.AgeVerificationGateway;
import com.fuzstar.backend.compliance.age.mapper.UserAgeProfileMapper;
import com.fuzstar.backend.compliance.age.model.UserAgeProfile;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

@Service
public class MinorProtectionService {

    private final UserAgeProfileMapper mapper;
    private final DynamicConfigService configService;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final List<AgeVerificationGateway> gateways;

    public MinorProtectionService(UserAgeProfileMapper mapper,
                                  DynamicConfigService configService,
                                  PasswordEncoder passwordEncoder,
                                  AuditLogService auditLogService,
                                  List<AgeVerificationGateway> gateways) {
        this.mapper = mapper;
        this.configService = configService;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
        this.gateways = gateways;
    }

    @Transactional
    public UserAgeProfile declareBirthYearMonth(Long userId, int birthYear, int birthMonth, String proofToken) {
        if (birthMonth < 1 || birthMonth > 12 || birthYear < 1900 || birthYear > YearMonth.now().getYear()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid birth year or month");
        }
        UserAgeProfile existing = mapper.selectById(userId);
        if (existing != null && existing.getLockedAt() != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Birth date is locked; submit an appeal to correct it");
        }

        int minAge = configService.getInt("compliance.minor.min_age_years");
        int adultAge = configService.getInt("compliance.minor.adult_age_years");
        AgeVerificationGateway gateway = resolveGateway();
        AgeVerificationGateway.AgeVerificationResult res = gateway.evaluate(birthYear, birthMonth, proofToken, minAge, adultAge);
        if (!res.allowedToRegister()) {
            throw new BusinessException(ErrorCode.AGE_RESTRICTED, "Minimum age requirement not met");
        }

        OffsetDateTime now = OffsetDateTime.now();
        UserAgeProfile profile = existing == null ? new UserAgeProfile() : existing;
        profile.setUserId(userId);
        profile.setBirthYear(birthYear);
        profile.setBirthMonth(birthMonth);
        profile.setAgeTier(res.ageTier());
        profile.setVerificationSource(gateway.providerName());
        profile.setVerificationProofHash(res.proofHash());
        if (profile.getTeenModeEnabled() == null) {
            profile.setTeenModeEnabled(false);
        }
        profile.setLockedAt(now);
        profile.setUpdatedAt(now);

        if (existing == null) {
            mapper.insert(profile);
        } else {
            mapper.updateById(profile);
        }
        return profile;
    }

    @Transactional
    public UserAgeProfile enableTeenMode(Long userId, String guardianPin) {
        if (guardianPin == null || !guardianPin.matches("^\\d{4,6}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Guardian PIN must be 4-6 digits");
        }
        OffsetDateTime now = OffsetDateTime.now();
        UserAgeProfile profile = mapper.selectById(userId);
        boolean isNew = (profile == null);
        if (!isNew && Boolean.TRUE.equals(profile.getTeenModeEnabled())) {
            if (profile.getGuardianPinHash() == null
                    || !passwordEncoder.matches(guardianPin, profile.getGuardianPinHash())) {
                throw new BusinessException(ErrorCode.INVALID_CREDENTIALS,
                        "Teen mode is already enabled; verify the current guardian PIN first");
            }
            return profile;
        }
        if (isNew) {
            profile = new UserAgeProfile();
            profile.setUserId(userId);
            profile.setAgeTier("UNKNOWN");
            profile.setVerificationSource("TEEN_MODE");
            profile.setVerificationProofHash("");
        }
        profile.setTeenModeEnabled(true);
        profile.setGuardianPinHash(passwordEncoder.encode(guardianPin));
        profile.setUpdatedAt(now);
        if (isNew) {
            mapper.insert(profile);
        } else {
            mapper.updateById(profile);
        }
        if (auditLogService != null) {
            auditLogService.record(userId, "TEEN_MODE_ENABLED", "USER", String.valueOf(userId), Map.of());
        }
        return profile;
    }

    @Transactional
    public UserAgeProfile disableTeenMode(Long userId, String guardianPin) {
        UserAgeProfile profile = mapper.selectById(userId);
        if (profile == null || !Boolean.TRUE.equals(profile.getTeenModeEnabled())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Teen mode is not enabled");
        }
        if (guardianPin == null || profile.getGuardianPinHash() == null
                || !passwordEncoder.matches(guardianPin, profile.getGuardianPinHash())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid guardian PIN");
        }
        profile.setTeenModeEnabled(false);
        profile.setGuardianPinHash(null);
        profile.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(profile);
        if (auditLogService != null) {
            auditLogService.record(userId, "TEEN_MODE_DISABLED", "USER", String.valueOf(userId), Map.of());
        }
        return profile;
    }

    @Transactional
    public UserAgeProfile moderatorMarkMinor(Long targetUserId, Long moderatorId, String reason) {
        OffsetDateTime now = OffsetDateTime.now();
        UserAgeProfile profile = mapper.selectById(targetUserId);
        boolean isNew = (profile == null);
        if (isNew) {
            profile = new UserAgeProfile();
            profile.setUserId(targetUserId);
            profile.setTeenModeEnabled(true);
            profile.setVerificationProofHash("");
        }
        profile.setAgeTier("MINOR_VERIFIED");
        profile.setVerificationSource("MODERATION_OVERRIDE");
        profile.setUpdatedAt(now);
        if (isNew) {
            mapper.insert(profile);
        } else {
            mapper.updateById(profile);
        }
        if (auditLogService != null) {
            auditLogService.record(moderatorId, "MINOR_VERIFIED_OVERRIDE", "USER", String.valueOf(targetUserId),
                    Map.of("reason", reason == null ? "" : reason));
        }
        return profile;
    }

    public String getEffectiveTier(Long userId) {
        UserAgeProfile profile = mapper.selectById(userId);
        if (profile == null) {
            return "UNKNOWN";
        }
        if ("MINOR_VERIFIED".equals(profile.getAgeTier())) {
            return "MINOR_VERIFIED";
        }
        if (profile.getBirthYear() != null && profile.getBirthMonth() != null) {
            int adultAge = configService.getInt("compliance.minor.adult_age_years");
            YearMonth now = YearMonth.now();
            YearMonth dob = YearMonth.of(profile.getBirthYear(), profile.getBirthMonth());
            int years = ((now.getYear() - dob.getYear()) * 12 + (now.getMonthValue() - dob.getMonthValue())) / 12;
            return years >= adultAge ? "ADULT" : "MINOR";
        }
        return profile.getAgeTier() == null ? "UNKNOWN" : profile.getAgeTier();
    }

    public boolean isCurfewActive(Long userId, LocalTime nowTime) {
        if (!configService.getBoolean("compliance.minor.curfew_enabled")) {
            return false;
        }
        UserAgeProfile profile = mapper.selectById(userId);
        if (profile == null) {
            return false;
        }
        boolean isMinorOrTeen = Boolean.TRUE.equals(profile.getTeenModeEnabled())
                || "MINOR".equals(getEffectiveTier(userId))
                || "MINOR_VERIFIED".equals(profile.getAgeTier());
        if (!isMinorOrTeen) {
            return false;
        }
        int startHour = configService.getInt("compliance.minor.curfew_start_hour");
        int endHour = configService.getInt("compliance.minor.curfew_end_hour");
        int hour = nowTime.getHour();
        if (startHour > endHour) {
            return hour >= startHour || hour < endHour;
        }
        return hour >= startHour && hour < endHour;
    }

    public UserAgeProfile getProfile(Long userId) {
        return mapper.selectById(userId);
    }

    private AgeVerificationGateway resolveGateway() {
        String provider = configService.getString("compliance.age_verification.provider");
        for (AgeVerificationGateway g : gateways) {
            if (g.providerName().equalsIgnoreCase(provider)) {
                return g;
            }
        }
        return gateways.stream()
                .filter(g -> "SELF_DECLARED".equalsIgnoreCase(g.providerName()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR, "No AgeVerificationGateway configured"));
    }
}
