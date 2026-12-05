package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * 图片存储与动态限制。目录与上限必须按部署环境显式配置。
 */
@ConfigurationProperties(prefix = "fuzstar.media")
public record MediaProperties(
        String baseDir,
        DataSize maxFileSize,
        Integer maxDimension,
        Integer maxPerPost,
        Integer uploadsPerHour,
        Duration uploadWindow,
        Integer feedPageSize) {

    public long maxBytes() {
        return maxFileSize == null ? 10 * 1024 * 1024L : maxFileSize.toBytes();
    }

    public int maxDim() {
        return maxDimension == null ? 10000 : maxDimension;
    }

    public int perPost() {
        return maxPerPost == null ? 9 : maxPerPost;
    }

    public int uploadLimit() {
        return uploadsPerHour == null ? 30 : uploadsPerHour;
    }

    public Duration uploadWin() {
        return uploadWindow == null ? Duration.ofHours(1) : uploadWindow;
    }

    public int feedSize() {
        return feedPageSize == null ? 20 : feedPageSize;
    }
}
