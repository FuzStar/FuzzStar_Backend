package com.fuzstar.backend.media.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.media.mapper.BlockedMediaHashMapper;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.mapper.MediaDirectUploadMapper;
import com.fuzstar.backend.media.model.BlockedMediaHash;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.media.model.MediaDirectUpload;
import com.fuzstar.backend.media.pipeline.ImageSanitizerPipeline;
import com.fuzstar.backend.media.pipeline.ShortClipValidator;
import com.fuzstar.backend.media.storage.S3StorageService;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.ImageSafetyRouter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);

    private final ImageSanitizerPipeline sanitizer;
    private final S3StorageService storage;
    private final MediaAssetMapper mediaRepo;
    private final DynamicConfigService configService;
    private final AbacPolicyEngine abac;
    private final ImageSafetyRouter imageSafetyRouter;
    @Autowired(required = false)
    private BlockedMediaHashMapper blockedMediaHashMapper;
    @Autowired
    private MediaAccessGuard mediaAccessGuard;
    @Autowired(required = false)
    private ModerationTaskMapper moderationTaskMapper;
    @Autowired(required = false)
    private MediaDirectUploadMapper directUploadMapper;
    @Autowired(required = false)
    private ShortClipValidator shortClipValidator;
    @Autowired(required = false)
    private TransactionTemplate transactionTemplate;

    private final Cache<String, List<BlockedMediaHash>> blockedHashCache = Caffeine.newBuilder()
            .maximumSize(2)
            .expireAfterWrite(Duration.ofSeconds(15))
            .build();

    public void evictBlockedHashCache() {
        blockedHashCache.invalidateAll();
    }

    public MediaService(ImageSanitizerPipeline sanitizer,
                        S3StorageService storage,
                        MediaAssetMapper mediaRepo,
                        DynamicConfigService configService,
                        AbacPolicyEngine abac) {
        this(sanitizer, storage, mediaRepo, configService, abac, null);
    }

    @Autowired
    public MediaService(ImageSanitizerPipeline sanitizer,
                        S3StorageService storage,
                        MediaAssetMapper mediaRepo,
                        DynamicConfigService configService,
                        AbacPolicyEngine abac,
                        ImageSafetyRouter imageSafetyRouter) {
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.mediaRepo = mediaRepo;
        this.configService = configService;
        this.abac = abac;
        this.imageSafetyRouter = imageSafetyRouter;
    }

    public MediaAsset uploadImage(Long ownerUserId, MultipartFile file, Boolean requestWatermark, String label) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Uploaded file is empty");
        }
        long dailyLimit = configService.getLong("media.quota.daily_upload_limit");
        if (mediaRepo.countUploadedSince(ownerUserId, OffsetDateTime.now().minusHours(24)) >= dailyLimit) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Daily upload quota reached: " + dailyLimit);
        }
        long totalLimit = configService.getLong("media.quota.total_bytes_limit");
        if (mediaRepo.sumTotalBytes(ownerUserId) + file.getSize() > totalLimit) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Total storage quota exceeded");
        }
        long maxSize = configService.getLong("media.max_file_size_bytes");
        if (maxSize > 0 && file.getSize() > maxSize) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Uploaded file exceeds max allowed size");
        }

        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Failed to read uploaded file");
        }

        if (imageSafetyRouter != null) {
            ContentSafetyGateway.SafetyCheckResult imgCheck = imageSafetyRouter.checkImage(raw, file.getContentType());
            if (imgCheck.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, imgCheck.reason());
            }
        }

        int maxDim = configService.getInt("media.max_dimension_px");
        List<String> allowedMimes = configService.getCsvList("media.allowed_mimes");
        int displayMaxWidth = configService.getInt("media.display_max_width");
        int thumbMaxWidth = configService.getInt("media.thumb_max_width");
        int quality = configService.getInt("media.display_quality");
        boolean globalWm = configService.getBoolean("media.watermark.enabled");
        boolean applyWm = globalWm && (requestWatermark == null || requestWatermark);
        if (label != null && label.length() > 64) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Watermark label too long (max 64)");
        }
        String cleanLabel = label == null ? "" : label.trim();
        if (cleanLabel.chars().anyMatch(Character::isISOControl)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Watermark label contains control characters");
        }
        String wmLabel = cleanLabel.isBlank() ? "UID " + ownerUserId : cleanLabel;
        String wmText = configService.getString("media.watermark.template").replace("{label}", wmLabel);
        int wmOpacity = configService.getInt("media.watermark.opacity");

        // Heavy image decoding, resizing, watermarking, and S3 upload run OUTSIDE DB transactions
        ImageSanitizerPipeline.SanitizedImage clean = sanitizer.process(
                raw, maxSize, maxDim, allowedMimes, displayMaxWidth, thumbMaxWidth,
                quality, applyWm, wmText, wmOpacity);

        if (blockedMediaHashMapper != null && clean.dhash() != null && !clean.dhash().isBlank()) {
            int threshold = configService.getInt("media.dhash.block_threshold");
            if (threshold <= 0) threshold = 6;
            List<BlockedMediaHash> blocked = blockedHashCache.get("all", k -> {
                List<BlockedMediaHash> rows = blockedMediaHashMapper.selectList(null);
                return rows == null ? List.of() : rows;
            });
            for (BlockedMediaHash b : blocked) {
                if (ImageSanitizerPipeline.hammingDistance(clean.dhash(), b.getDhash()) <= threshold) {
                    throw new BusinessException(ErrorCode.CONTENT_BLOCKED, "Image matches blocked perceptual hash");
                }
            }
        }

        String baseId = UUID.randomUUID().toString().replace("-", "");
        String originalKey = "original/" + ownerUserId + "/" + baseId + ".jpg";
        String displayKey = "display/" + ownerUserId + "/" + baseId + ".jpg";
        String thumbKey = "thumb/" + ownerUserId + "/" + baseId + ".jpg";

        storage.putObject(originalKey, clean.originalBytes(), clean.mimeType());
        storage.putObject(displayKey, clean.displayBytes(), clean.mimeType());
        storage.putObject(thumbKey, clean.thumbBytes(), clean.mimeType());

        MediaAsset asset = new MediaAsset();
        asset.setOwnerUserId(ownerUserId);
        asset.setBucket(storage.getBucket());
        asset.setOriginalKey(originalKey);
        asset.setDisplayKey(displayKey);
        asset.setThumbKey(thumbKey);
        asset.setMimeType(clean.mimeType());
        asset.setWidth(clean.width());
        asset.setHeight(clean.height());
        asset.setSizeBytes((long) clean.displayBytes().length);
        asset.setSha256(clean.sha256());
        asset.setDhash(clean.dhash() == null ? "" : clean.dhash());
        asset.setExifStripped(true);
        asset.setWatermarkApplied(clean.watermarkApplied());
        asset.setWatermarkText(clean.watermarkApplied() ? wmText : null);
        String modMode = configService.getString("moderation.mode");
        asset.setModerationStatus("REVIEW_THEN_POST".equals(modMode) ? "PENDING" : "APPROVED");
        asset.setCreatedAt(OffsetDateTime.now());

        try {
            Runnable persistOp = () -> {
                mediaRepo.insert(asset);
                if ("PENDING".equals(asset.getModerationStatus()) && moderationTaskMapper != null) {
                    ModerationTask task = new ModerationTask();
                    task.setTargetType("MEDIA");
                    task.setTargetId(asset.getId());
                    task.setStatus("PENDING");
                    task.setReason("Pre-publish media review");
                    task.setCreatedAt(OffsetDateTime.now());
                    moderationTaskMapper.insert(task);
                }
            };
            if (transactionTemplate != null) {
                transactionTemplate.executeWithoutResult(status -> persistOp.run());
            } else {
                persistOp.run();
            }
        } catch (RuntimeException dbEx) {
            // Compensate S3 uploads if the short DB metadata write fails
            safeDeleteObject(originalKey);
            safeDeleteObject(displayKey);
            safeDeleteObject(thumbKey);
            throw dbEx;
        }
        return asset;
    }

    private void safeDeleteObject(String key) {
        try {
            storage.deleteObject(key);
        } catch (Exception e) {
            log.warn("Failed to delete rolled-back storage object key={}: {}", key, e.getMessage());
        }
    }

    public Map<String, Object> getPresignedUrls(Long mediaId, Long viewerId, String viewerRole) {
        MediaAsset asset = mediaRepo.selectById(mediaId);
        if (asset == null || asset.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Media not found");
        }
        if (mediaAccessGuard != null) {
            mediaAccessGuard.assertCanView(asset, viewerId, viewerRole);
        } else {
            // Fallback for lightweight test constructions only; production always injects the guard.
            abac.assertCanView(viewerId, viewerRole, asset.getOwnerUserId(), "PUBLIC", asset.getModerationStatus());
        }
        int ttl = configService.getInt("media.presign_ttl_seconds");
        if (ttl <= 0) {
            ttl = 300;
        }
        // Never expose permanent raw original URL to non-owners
        String displayUrl = storage.presignGet(asset.getDisplayKey(), ttl);
        String thumbUrl = storage.presignGet(asset.getThumbKey(), ttl);
        return Map.of(
                "mediaId", asset.getId(),
                "displayUrl", displayUrl,
                "thumbUrl", thumbUrl,
                "expiresInSeconds", ttl,
                "watermarkApplied", asset.getWatermarkApplied()
        );
    }

    @Transactional
    public Map<String, Object> presignDirectUpload(Long ownerUserId, String mimeType, long sizeBytes, String kind) {
        if (!configService.getBoolean("media.direct_upload.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Direct uploads are disabled");
        }
        if (directUploadMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Direct upload repository unavailable");
        }
        String normMime = mimeType == null ? "" : mimeType.trim().toLowerCase();
        if (!java.util.Set.of("image/jpeg", "image/png", "image/webp", "image/gif", "video/mp4", "video/webm").contains(normMime)) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Unsupported direct upload MIME type: " + normMime);
        }
        long maxBytes = Math.max(1L, configService.getLong("media.direct_upload.max_bytes"));
        if (sizeBytes <= 0 || sizeBytes > maxBytes) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "File size must be between 1 and " + maxBytes + " bytes");
        }
        int ttl = Math.max(60, configService.getInt("media.direct_upload.presign_ttl_seconds"));
        String ext = switch (normMime) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            case "image/gif" -> ".gif";
            case "video/mp4" -> ".mp4";
            case "video/webm" -> ".webm";
            default -> ".jpg";
        };
        String key = "direct/" + ownerUserId + "/" + UUID.randomUUID().toString().replace("-", "") + ext;
        OffsetDateTime now = OffsetDateTime.now();
        MediaDirectUpload session = new MediaDirectUpload();
        session.setOwnerUserId(ownerUserId);
        session.setObjectKey(key);
        session.setMimeType(normMime);
        session.setExpectedSizeBytes(sizeBytes);
        session.setKind("CLIP".equalsIgnoreCase(kind) ? "CLIP" : "IMAGE");
        session.setStatus("ISSUED");
        session.setCreatedAt(now);
        session.setExpiresAt(now.plusSeconds(ttl));
        directUploadMapper.insert(session);

        String putUrl = storage.presignPut(key, normMime, ttl);
        return Map.of(
                "uploadId", session.getId(),
                "objectKey", key,
                "putUrl", putUrl,
                "expiresAt", session.getExpiresAt().toString(),
                "expiresInSeconds", ttl
        );
    }

    @Transactional
    public MediaAsset completeDirectUpload(Long ownerUserId, Long uploadId) {
        if (directUploadMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Direct upload repository unavailable");
        }
        MediaDirectUpload session = directUploadMapper.selectById(uploadId);
        if (session == null || !ownerUserId.equals(session.getOwnerUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Direct upload session not found");
        }
        if (!"ISSUED".equals(session.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Direct upload already processed");
        }
        if (session.getExpiresAt() != null && session.getExpiresAt().isBefore(OffsetDateTime.now())) {
            session.setStatus("EXPIRED");
            directUploadMapper.updateById(session);
            throw new BusinessException(ErrorCode.CONFLICT, "Direct upload URL expired");
        }
        session.setStatus("COMPLETED");
        directUploadMapper.updateById(session);

        MediaAsset asset = new MediaAsset();
        asset.setOwnerUserId(ownerUserId);
        asset.setBucket(storage.getBucket());
        asset.setOriginalKey(session.getObjectKey());
        asset.setDisplayKey(session.getObjectKey());
        asset.setThumbKey(session.getObjectKey());
        asset.setMimeType(session.getMimeType());
        asset.setWidth(0);
        asset.setHeight(0);
        asset.setSizeBytes(session.getExpectedSizeBytes());
        asset.setSha256(com.fuzstar.backend.common.util.HashUtils.sha256Hex(session.getObjectKey()));
        asset.setDhash("");
        asset.setExifStripped(false);
        asset.setWatermarkApplied(false);
        asset.setModerationStatus("PENDING");
        asset.setCreatedAt(OffsetDateTime.now());
        mediaRepo.insert(asset);

        if (moderationTaskMapper != null) {
            ModerationTask task = new ModerationTask();
            task.setTargetType("MEDIA");
            task.setTargetId(asset.getId());
            task.setStatus("PENDING");
            task.setReason("Direct upload review");
            task.setCreatedAt(OffsetDateTime.now());
            moderationTaskMapper.insert(task);
        }
        return asset;
    }

    @Transactional
    public MediaAsset uploadShortClip(Long ownerUserId, MultipartFile file, int durationSeconds) {
        if (shortClipValidator == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Short clip validator unavailable");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Failed to read uploaded clip");
        }
        String mime = shortClipValidator.validate(bytes, bytes.length, durationSeconds);
        String ext = switch (mime) {
            case "image/gif" -> ".gif";
            case "video/webm" -> ".webm";
            default -> ".mp4";
        };
        String key = "clips/" + ownerUserId + "/" + UUID.randomUUID().toString().replace("-", "") + ext;
        storage.putObject(key, bytes, mime);

        MediaAsset asset = new MediaAsset();
        asset.setOwnerUserId(ownerUserId);
        asset.setBucket(storage.getBucket());
        asset.setOriginalKey(key);
        asset.setDisplayKey(key);
        asset.setThumbKey(key);
        asset.setMimeType(mime);
        asset.setWidth(0);
        asset.setHeight(0);
        asset.setSizeBytes((long) bytes.length);
        asset.setSha256(com.fuzstar.backend.common.util.HashUtils.sha256Hex(key));
        asset.setDhash("");
        asset.setExifStripped(false);
        asset.setWatermarkApplied(false);
        String modMode = configService.getString("moderation.mode");
        asset.setModerationStatus("REVIEW_THEN_POST".equals(modMode) ? "PENDING" : "APPROVED");
        asset.setCreatedAt(OffsetDateTime.now());
        mediaRepo.insert(asset);

        if ("PENDING".equals(asset.getModerationStatus()) && moderationTaskMapper != null) {
            ModerationTask task = new ModerationTask();
            task.setTargetType("MEDIA");
            task.setTargetId(asset.getId());
            task.setStatus("PENDING");
            task.setReason("Pre-publish clip review");
            task.setCreatedAt(OffsetDateTime.now());
            moderationTaskMapper.insert(task);
        }
        return asset;
    }
}
