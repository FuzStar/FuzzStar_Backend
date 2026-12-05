package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 热门排序：窗口内 like 与评论（回复）加权求和，越新内容越可能上榜。
 */
@ConfigurationProperties(prefix = "fuzstar.hot")
public record HotProperties(
        Integer windowDays,
        Integer likeWeight,
        Integer commentWeight) {

    public int days() {
        return windowDays == null ? 7 : windowDays;
    }

    public int likeW() {
        return likeWeight == null ? 3 : likeWeight;
    }

    public int commentW() {
        return commentWeight == null ? 2 : commentWeight;
    }
}
