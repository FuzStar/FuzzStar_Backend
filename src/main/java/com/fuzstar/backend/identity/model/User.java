package com.fuzstar.backend.identity.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "users", autoResultMap = true)
public class User {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String username;
    private String nickname;
    private String email;
    private Boolean emailVerified;
    private String phoneHash;
    private String passwordHash;
    private Long avatarMediaId;
    private Long bannerMediaId;
    private String bio;
    private String pronouns;
    private String region;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> creatorRoles;
    private String creatorStatusBadge;
    private Boolean creatorDirectoryListed;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> interestTags;
    private Long primaryFursonaId;
    private LocalDate birthday;
    private Boolean showBirthday;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String externalLinks;
    private String status; // ACTIVE, PENDING_DELETION, DELETED, MEMORIALIZED
    private Integer securityVersion;
    private String role; // USER, MODERATOR, ADMIN
    private OffsetDateTime lastLoginAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private OffsetDateTime deletedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public Boolean getEmailVerified() { return emailVerified; }
    public void setEmailVerified(Boolean emailVerified) { this.emailVerified = emailVerified; }
    public String getPhoneHash() { return phoneHash; }
    public void setPhoneHash(String phoneHash) { this.phoneHash = phoneHash; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public Long getAvatarMediaId() { return avatarMediaId; }
    public void setAvatarMediaId(Long avatarMediaId) { this.avatarMediaId = avatarMediaId; }
    public Long getBannerMediaId() { return bannerMediaId; }
    public void setBannerMediaId(Long bannerMediaId) { this.bannerMediaId = bannerMediaId; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public String getPronouns() { return pronouns; }
    public void setPronouns(String pronouns) { this.pronouns = pronouns; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public List<String> getCreatorRoles() { return creatorRoles; }
    public void setCreatorRoles(List<String> creatorRoles) { this.creatorRoles = creatorRoles; }
    public String getCreatorStatusBadge() { return creatorStatusBadge; }
    public void setCreatorStatusBadge(String creatorStatusBadge) { this.creatorStatusBadge = creatorStatusBadge; }
    public Boolean getCreatorDirectoryListed() { return creatorDirectoryListed; }
    public void setCreatorDirectoryListed(Boolean creatorDirectoryListed) { this.creatorDirectoryListed = creatorDirectoryListed; }
    public List<String> getInterestTags() { return interestTags; }
    public void setInterestTags(List<String> interestTags) { this.interestTags = interestTags; }
    public Long getPrimaryFursonaId() { return primaryFursonaId; }
    public void setPrimaryFursonaId(Long primaryFursonaId) { this.primaryFursonaId = primaryFursonaId; }
    public LocalDate getBirthday() { return birthday; }
    public void setBirthday(LocalDate birthday) { this.birthday = birthday; }
    public Boolean getShowBirthday() { return showBirthday; }
    public void setShowBirthday(Boolean showBirthday) { this.showBirthday = showBirthday; }
    public String getExternalLinks() { return externalLinks; }
    public void setExternalLinks(String externalLinks) { this.externalLinks = externalLinks; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getSecurityVersion() { return securityVersion; }
    public void setSecurityVersion(Integer securityVersion) { this.securityVersion = securityVersion; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public OffsetDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(OffsetDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public OffsetDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(OffsetDateTime deletedAt) { this.deletedAt = deletedAt; }
}
