package com.fuzzstar.backend.module.interact.entity;

import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 复合主键 (follower_id, followee_id)，不走 MP 的 Id 方法 */
@TableName("t_follow")
public class FollowEntity {

    private Long followerId;
    private Long followeeId;
    private LocalDateTime createdAt;

    public Long getFollowerId() {
        return followerId;
    }

    public void setFollowerId(Long followerId) {
        this.followerId = followerId;
    }

    public Long getFolloweeId() {
        return followeeId;
    }

    public void setFolloweeId(Long followeeId) {
        this.followeeId = followeeId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
