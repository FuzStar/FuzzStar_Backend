package com.fuzzstar.backend.module.interact.entity;

import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 复合主键 (user_id, target_type, target_id)，不走 MP 的 Id 方法 */
@TableName("t_like")
public class LikeEntity {

    public static final int TYPE_POST = 1;
    public static final int TYPE_COMMENT = 2;
    public static final int TYPE_TOPIC = 3;
    public static final int TYPE_TOPIC_REPLY = 4;

    private Long userId;
    private Integer targetType;
    private Long targetId;
    private LocalDateTime createdAt;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Integer getTargetType() {
        return targetType;
    }

    public void setTargetType(Integer targetType) {
        this.targetType = targetType;
    }

    public Long getTargetId() {
        return targetId;
    }

    public void setTargetId(Long targetId) {
        this.targetId = targetId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
