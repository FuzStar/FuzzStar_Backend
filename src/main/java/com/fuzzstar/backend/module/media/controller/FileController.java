package com.fuzzstar.backend.module.media.controller;

import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * 图片文件读取。路径由"年月段 + uuid 文件名"组成，逐段白名单校验，杜绝路径穿越。
 */
@RestController
public class FileController {

    /** 存储名固定为 yyyy/MM/uuid.ext，不接受任何其他形态 */
    private static final Pattern STORAGE_PATH = Pattern.compile(
            "^\\d{4}/\\d{2}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png|gif)$");

    private final com.fuzzstar.backend.common.properties.MediaProperties mediaProps;

    public FileController(com.fuzzstar.backend.common.properties.MediaProperties mediaProps) {
        this.mediaProps = mediaProps;
    }

    @GetMapping("/media/{year}/{month}/{name}")
    public ResponseEntity<FileSystemResource> serve(@PathVariable String year,
                                                    @PathVariable String month,
                                                    @PathVariable String name) {
        String storageName = year + "/" + month + "/" + name;
        if (!STORAGE_PATH.matcher(storageName).matches()) {
            throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
        }
        Path file = Path.of(mediaProps.baseDir() == null ? "./data/media" : mediaProps.baseDir())
                .toAbsolutePath().normalize().resolve(storageName).normalize();
        if (!file.startsWith(Path.of(mediaProps.baseDir() == null ? "./data/media" : mediaProps.baseDir())
                .toAbsolutePath().normalize()) || !Files.isRegularFile(file)) {
            throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
        }

        String ext = storageName.substring(storageName.lastIndexOf('.') + 1);
        MediaType mediaType = switch (ext) {
            case "jpg" -> MediaType.IMAGE_JPEG;
            case "png" -> MediaType.IMAGE_PNG;
            case "gif" -> MediaType.IMAGE_GIF;
            default -> throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
        };
        return ResponseEntity.ok()
                .contentType(mediaType)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
                .body(new FileSystemResource(file));
    }
}
