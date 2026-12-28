package com.fuzstar.backend.growth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.growth.mapper.ConventionOrganizerClaimMapper;
import com.fuzstar.backend.growth.mapper.ConventionSubmissionMapper;
import com.fuzstar.backend.growth.model.ConventionOrganizerClaim;
import com.fuzstar.backend.growth.model.ConventionSubmission;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class ConventionCommunityService {

    private final ConventionSubmissionMapper submissionMapper;
    private final ConventionOrganizerClaimMapper claimMapper;
    private final ConventionMapper conventionMapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    @Autowired(required = false)
    private GrowthAndPointsService growthService;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;

    public ConventionCommunityService(ConventionSubmissionMapper submissionMapper,
                                      ConventionOrganizerClaimMapper claimMapper,
                                      ConventionMapper conventionMapper,
                                      DynamicConfigService configService,
                                      AuditLogService auditLogService) {
        this.submissionMapper = submissionMapper;
        this.claimMapper = claimMapper;
        this.conventionMapper = conventionMapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public ConventionSubmission submit(Long userId, String submissionType, Long targetConventionId,
                                       String slug, String name, String city, String venue,
                                       LocalDate startDate, LocalDate endDate, String websiteUrl,
                                       String sourceProofUrl, String description) {
        if (!configService.getBoolean("convention.submission.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Convention submissions are disabled");
        }
        validateUrl(sourceProofUrl, true, "Source proof URL must be HTTPS");
        String website = websiteUrl == null ? "" : websiteUrl.trim();
        if (!website.isEmpty()) {
            validateUrl(website, false, "Website URL must be HTTP(S)");
        }
        String kind = "CORRECTION".equalsIgnoreCase(submissionType) ? "CORRECTION" : "NEW_CONVENTION";
        if ("CORRECTION".equals(kind) && targetConventionId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "targetConventionId is required for CORRECTION submissions");
        }
        String normalizedSlug = slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT);
        if ("NEW_CONVENTION".equals(kind)) {
            if (!normalizedSlug.matches("^[a-z0-9][a-z0-9-]{1,62}$")) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid convention slug");
            }
        }
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "endDate must not be before startDate");
        }
        if (targetConventionId != null && conventionMapper.selectById(targetConventionId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Target convention not found");
        }
        String rawName = name == null ? "" : name;
        String safeName = (safety == null ? rawName : safety.sanitizePlainText(rawName));
        safeName = safeName == null ? "" : safeName.trim();
        if (safeName.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Convention name is required");
        }
        String safeCity = city == null ? "" : (safety == null ? city.trim() : safety.sanitizePlainText(city));
        String safeVenue = venue == null ? "" : (safety == null ? venue.trim() : safety.sanitizePlainText(venue));
        String safeDescription = description == null ? ""
                : (safety == null ? description.trim() : safety.sanitizeMarkdownText(description));
        OffsetDateTime now = OffsetDateTime.now();
        ConventionSubmission row = new ConventionSubmission();
        row.setSubmissionType(kind);
        row.setTargetConventionId(targetConventionId);
        row.setSlug(normalizedSlug);
        row.setName(safeName);
        row.setCity(safeCity);
        row.setVenue(safeVenue);
        row.setStartDate(startDate);
        row.setEndDate(endDate);
        row.setWebsiteUrl(website);
        row.setSourceProofUrl(sourceProofUrl.trim());
        row.setDescription(safeDescription);
        row.setSubmittedBy(userId);
        row.setStatus("PENDING");
        row.setReviewNote("");
        row.setCreatedAt(now);
        submissionMapper.insert(row);
        return row;
    }

    @Transactional
    public ConventionSubmission reviewSubmission(Long id, Long reviewerId, boolean approve, String note) {
        ConventionSubmission row = submissionMapper.selectById(id);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Submission not found");
        }
        if (!"PENDING".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Submission is already " + row.getStatus());
        }
        row.setStatus(approve ? "APPROVED" : "REJECTED");
        row.setReviewerId(reviewerId);
        row.setReviewNote(note == null ? "" : note.trim());
        row.setReviewedAt(OffsetDateTime.now());
        submissionMapper.updateById(row);

        if (approve && "NEW_CONVENTION".equals(row.getSubmissionType()) && !row.getSlug().isBlank()) {
            Long existing = conventionMapper.selectCount(new LambdaQueryWrapper<Convention>()
                    .eq(Convention::getSlug, row.getSlug()));
            if (existing != null && existing > 0) {
                throw new BusinessException(ErrorCode.CONFLICT, "Convention slug already exists: " + row.getSlug());
            }
            Convention con = new Convention();
            con.setSlug(row.getSlug());
            con.setName(row.getName());
            con.setCity(row.getCity());
            con.setVenueName(row.getVenue());
            con.setStartDate(row.getStartDate());
            con.setEndDate(row.getEndDate());
            con.setOfficialInfoUrl(row.getWebsiteUrl());
            con.setSummary(row.getDescription());
            con.setDetailMarkdown(row.getDescription());
            con.setStatus("PUBLISHED");
            con.setCreatedBy(reviewerId);
            con.setCreatedAt(OffsetDateTime.now());
            con.setUpdatedAt(OffsetDateTime.now());
            conventionMapper.insert(con);
        } else if (approve && "CORRECTION".equals(row.getSubmissionType()) && row.getTargetConventionId() != null) {
            Convention con = conventionMapper.selectById(row.getTargetConventionId());
            if (con != null) {
                if (row.getName() != null && !row.getName().isBlank()) con.setName(row.getName());
                if (row.getCity() != null && !row.getCity().isBlank()) con.setCity(row.getCity());
                if (row.getVenue() != null && !row.getVenue().isBlank()) con.setVenueName(row.getVenue());
                if (row.getStartDate() != null) con.setStartDate(row.getStartDate());
                if (row.getEndDate() != null) con.setEndDate(row.getEndDate());
                if (row.getWebsiteUrl() != null && !row.getWebsiteUrl().isBlank()) con.setOfficialInfoUrl(row.getWebsiteUrl());
                if (row.getDescription() != null && !row.getDescription().isBlank()) {
                    con.setSummary(row.getDescription());
                    con.setDetailMarkdown(row.getDescription());
                }
                con.setUpdatedAt(OffsetDateTime.now());
                conventionMapper.updateById(con);
            }
        }
        if (approve && growthService != null && configService.getBoolean("growth.enabled")) {
            long xp = configService.getLong("growth.reward.convention_approved_xp");
            long pts = configService.getLong("growth.reward.convention_approved_points");
            growthService.awardAction(row.getSubmittedBy(), "CONVENTION_APPROVED", xp, pts,
                    "CONVENTION_SUBMISSION", String.valueOf(id), row.getName());
        }
        if (auditLogService != null) {
            auditLogService.record(reviewerId, approve ? "CONVENTION_SUBMISSION_APPROVED" : "CONVENTION_SUBMISSION_REJECTED",
                    "CONVENTION_SUBMISSION", String.valueOf(id), Map.of("name", row.getName()));
        }
        return row;
    }

    public List<ConventionSubmission> listPendingSubmissions() {
        return submissionMapper.selectList(new LambdaQueryWrapper<ConventionSubmission>()
                .eq(ConventionSubmission::getStatus, "PENDING")
                .orderByAsc(ConventionSubmission::getCreatedAt));
    }

    @Transactional
    public ConventionOrganizerClaim issueClaim(Long conventionId, Long userId, String platform, String profileUrl) {
        if (!configService.getBoolean("convention.claim.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Convention organizer claims are disabled");
        }
        validateUrl(profileUrl, true, "Official profile URL must be HTTPS");
        Convention convention = conventionMapper.selectById(conventionId);
        if (convention == null || !"PUBLISHED".equals(convention.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Convention not found");
        }
        int ttlHours = Math.max(1, configService.getInt("convention.claim.challenge_ttl_hours"));
        String code = "FS-CON-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        OffsetDateTime now = OffsetDateTime.now();

        ConventionOrganizerClaim claim = new ConventionOrganizerClaim();
        claim.setConventionId(conventionId);
        claim.setApplicantUserId(userId);
        claim.setOfficialPlatform(platform.trim().toUpperCase(Locale.ROOT));
        claim.setOfficialProfileUrl(profileUrl.trim());
        claim.setChallengeCode(code);
        claim.setChallengeExpiresAt(now.plusHours(ttlHours));
        claim.setStatus("CHALLENGE_ISSUED");
        claim.setReviewNote("");
        claim.setCreatedAt(now);
        claimMapper.insert(claim);
        return claim;
    }

    @Transactional
    public ConventionOrganizerClaim submitClaim(Long claimId, Long userId) {
        ConventionOrganizerClaim claim = claimMapper.selectById(claimId);
        if (claim == null || !claim.getApplicantUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Organizer claim not found");
        }
        if (!"CHALLENGE_ISSUED".equals(claim.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Claim cannot be submitted in status " + claim.getStatus());
        }
        if (claim.getChallengeExpiresAt() != null && claim.getChallengeExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Claim challenge code has expired");
        }
        claim.setStatus("PENDING_REVIEW");
        claimMapper.updateById(claim);
        return claim;
    }

    @Transactional
    public ConventionOrganizerClaim reviewClaim(Long claimId, Long reviewerId, boolean approve, String note) {
        ConventionOrganizerClaim claim = claimMapper.selectById(claimId);
        if (claim == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Organizer claim not found");
        }
        if (!"PENDING_REVIEW".equals(claim.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Organizer claim is already reviewed");
        }
        claim.setStatus(approve ? "APPROVED" : "REJECTED");
        claim.setReviewerId(reviewerId);
        claim.setReviewNote(note == null ? "" : note.trim());
        claim.setReviewedAt(OffsetDateTime.now());
        claimMapper.updateById(claim);
        if (auditLogService != null) {
            auditLogService.record(reviewerId, approve ? "CONVENTION_CLAIM_APPROVED" : "CONVENTION_CLAIM_REJECTED",
                    "CONVENTION", String.valueOf(claim.getConventionId()), Map.of("claimId", String.valueOf(claimId)));
        }
        return claim;
    }

    private void validateUrl(String raw, boolean requireHttps, String message) {
        if (raw == null || raw.length() > 500) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, message);
        }
        String value = raw.trim();
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            boolean allowedScheme = requireHttps
                    ? "https".equalsIgnoreCase(scheme)
                    : ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
            if (!allowedScheme || uri.getHost() == null || uri.getHost().isBlank()
                    || uri.getUserInfo() != null || uri.getRawUserInfo() != null) {
                throw new IllegalArgumentException("invalid url");
            }
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, message);
        }
    }
}
