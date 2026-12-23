package com.fuzstar.backend.media.pipeline;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.stereotype.Component;

/**
 * Validates short fursuit clips (MP4/WebM) and animated GIFs via magic bytes, size, and duration limits.
 */
@Component
public class ShortClipValidator {
    private final DynamicConfigService configService;

    public ShortClipValidator(DynamicConfigService configService) {
        this.configService = configService;
    }

    public String validate(byte[] headerBytes, long sizeBytes, int durationSeconds) {
        if (!configService.getBoolean("media.clip.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Short clip uploads are currently disabled");
        }
        long maxBytes = Math.max(1024L, configService.getLong("media.clip.max_size_bytes"));
        int maxDuration = Math.max(1, configService.getInt("media.clip.max_duration_seconds"));
        if (sizeBytes <= 0 || sizeBytes > maxBytes) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Clip file size exceeds limit (" + maxBytes + " bytes)");
        }
        if (durationSeconds < 0 || durationSeconds > maxDuration) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Clip duration exceeds limit (" + maxDuration + "s)");
        }
        String mime = detectClipMime(headerBytes);
        if (mime == null) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Only GIF, MP4, and WebM short clips are supported");
        }
        return mime;
    }

    public static String detectClipMime(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return null;
        }
        // GIF87a / GIF89a
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a') {
            return "image/gif";
        }
        // MP4 ftyp box at offset 4..7
        if (bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p') {
            return "video/mp4";
        }
        // WebM / Matroska EBML header 0x1A45DFA3
        if ((bytes[0] & 0xFF) == 0x1A && (bytes[1] & 0xFF) == 0x45
                && (bytes[2] & 0xFF) == 0xDF && (bytes[3] & 0xFF) == 0xA3) {
            return "video/webm";
        }
        return null;
    }
}
