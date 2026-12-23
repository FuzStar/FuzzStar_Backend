package com.fuzstar.backend.engagement.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("convention_meetups")
public class ConventionMeetup {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long conventionId;
    private String title;
    private String location;
    private String themeNote;
    private OffsetDateTime meetAt;
    private Long organizerId;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getConventionId() { return conventionId; }
    public void setConventionId(Long conventionId) { this.conventionId = conventionId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getThemeNote() { return themeNote; }
    public void setThemeNote(String themeNote) { this.themeNote = themeNote; }
    public OffsetDateTime getMeetAt() { return meetAt; }
    public void setMeetAt(OffsetDateTime meetAt) { this.meetAt = meetAt; }
    public Long getOrganizerId() { return organizerId; }
    public void setOrganizerId(Long organizerId) { this.organizerId = organizerId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
