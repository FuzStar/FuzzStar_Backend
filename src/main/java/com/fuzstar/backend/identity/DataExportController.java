package com.fuzstar.backend.identity;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.convention.mapper.ConventionCheckinMapper;
import com.fuzstar.backend.convention.model.ConventionCheckin;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRevisionMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaRevision;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.DataExportJob;
import com.fuzstar.backend.identity.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Personal Data Export (PIPL Compliance)")
public class DataExportController {

    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final FursonaMapper fursonaMapper;
    private final FursonaRevisionMapper revisionMapper;
    private final FursuitMapper fursuitMapper;
    private final ArtworkMapper artworkMapper;
    private final ConventionCheckinMapper checkinMapper;

    public DataExportController(UserMapper userMapper,
                                UserPrivacySettingMapper privacyMapper,
                                FursonaMapper fursonaMapper,
                                FursonaRevisionMapper revisionMapper,
                                FursuitMapper fursuitMapper,
                                ArtworkMapper artworkMapper,
                                ConventionCheckinMapper checkinMapper) {
        this.userMapper = userMapper;
        this.privacyMapper = privacyMapper;
        this.fursonaMapper = fursonaMapper;
        this.revisionMapper = revisionMapper;
        this.fursuitMapper = fursuitMapper;
        this.artworkMapper = artworkMapper;
        this.checkinMapper = checkinMapper;
    }

    @Autowired(required = false)
    private AsyncDataExportService asyncDataExportService;

    @GetMapping("/api/v1/account/data-export")
    @RateLimit(configKey = "ratelimit.default_per_minute")
    @Operation(summary = "Export current user's personal data archive (JSON; excludes password/phone hashes)")
    public ApiResponse<Map<String, Object>> export(@AuthenticationPrincipal AuthPrincipal principal) {
        User u = userMapper.selectById(principal.userId());
        if (u == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", u.getId());
        profile.put("username", u.getUsername());
        profile.put("nickname", u.getNickname());
        profile.put("email", u.getEmail());
        profile.put("bio", u.getBio());
        profile.put("pronouns", u.getPronouns());
        profile.put("region", u.getRegion());
        profile.put("creatorRoles", u.getCreatorRoles());
        profile.put("interestTags", u.getInterestTags());
        profile.put("birthday", u.getBirthday());
        profile.put("externalLinks", u.getExternalLinks());
        profile.put("createdAt", u.getCreatedAt());

        List<Fursona> fursonas = fursonaMapper.selectList(new LambdaQueryWrapper<Fursona>()
                .eq(Fursona::getOwnerUserId, u.getId()).last("LIMIT 1000"));
        List<FursonaRevision> revisions = revisionMapper.selectList(new LambdaQueryWrapper<FursonaRevision>()
                .eq(FursonaRevision::getCreatedBy, u.getId()).last("LIMIT 1000"));
        List<Fursuit> fursuits = fursuitMapper.selectList(new LambdaQueryWrapper<Fursuit>()
                .eq(Fursuit::getOwnerUserId, u.getId()).last("LIMIT 1000"));
        List<Artwork> artworks = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getAuthorUserId, u.getId()).last("LIMIT 1000"));
        List<ConventionCheckin> checkins = checkinMapper.selectList(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getUserId, u.getId()).last("LIMIT 1000"));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("exportedAt", OffsetDateTime.now());
        payload.put("profile", profile);
        payload.put("privacySettings", privacyMapper.selectById(u.getId()));
        payload.put("fursonas", fursonas);
        payload.put("fursonaRevisions", revisions);
        payload.put("fursuits", fursuits);
        payload.put("artworks", artworks);
        payload.put("conventionCheckins", checkins);
        return ApiResponse.ok(payload);
    }

    @PostMapping("/api/v1/account/data-export/async")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Create an async ZIP personal data export archive uploaded to private S3")
    public ApiResponse<DataExportJob> createAsyncExport(@AuthenticationPrincipal AuthPrincipal principal) {
        if (asyncDataExportService == null) {
            throw new BusinessException(com.fuzstar.backend.common.api.ErrorCode.FEATURE_DISABLED, "Async export service unavailable");
        }
        Map<String, Object> payload = export(principal).data();
        return ApiResponse.ok(asyncDataExportService.createZipExport(principal.userId(), payload));
    }

    @GetMapping("/api/v1/account/data-export/jobs/{jobId}")
    @Operation(summary = "Get async data export job status and presigned download URL")
    public ApiResponse<Map<String, Object>> getAsyncExportJob(@AuthenticationPrincipal AuthPrincipal principal,
                                                              @PathVariable Long jobId) {
        if (asyncDataExportService == null) {
            throw new BusinessException(com.fuzstar.backend.common.api.ErrorCode.FEATURE_DISABLED, "Async export service unavailable");
        }
        return ApiResponse.ok(asyncDataExportService.getJobStatus(principal.userId(), jobId));
    }
}
