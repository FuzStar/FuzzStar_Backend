package com.fuzzstar.backend.module.feed.entity;

import com.baomidou.mybatisplus.annotation.TableName;

@TableName("t_post_media")
public class PostMediaEntity {

    private Long postId;
    private Long mediaId;
    private Integer sort;

    public Long getPostId() {
        return postId;
    }

    public void setPostId(Long postId) {
        this.postId = postId;
    }

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
    }

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }
}
