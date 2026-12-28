package com.fuzstar.backend.identity.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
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
import com.fuzstar.backend.identity.AsyncDataExportService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.DataExportJob;
import com.fuzstar.backend.identity.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DataExportService {

    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final FursonaMapper fursonaMapper;
    private final FursonaRevisionMapper revisionMapper;
    private final FursuitMapper fursuitMapper;
    private final ArtworkMapper artworkMapper;
    private final ConventionCheckinMapper checkinMapper;
    @Autowired(required = false)
    private AsyncDataExportService asyncDataExportService;

    public DataExportService(UserMapper userMapper,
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

    public Map<String, Object> export(Long userId) {
        User u = userMapper.selectById(userId);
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
        return payload;
    }

    public DataExportJob createAsyncExport(Long userId) {
        if (asyncDataExportService == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Async export service unavailable");
        }
        return asyncDataExportService.createZipExport(userId, export(userId));
    }

    public Map<String, Object> getAsyncExportJob(Long userId, Long jobId) {
        if (asyncDataExportService == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Async export service unavailable");
        }
        return asyncDataExportService.getJobStatus(userId, jobId);
    }
}
