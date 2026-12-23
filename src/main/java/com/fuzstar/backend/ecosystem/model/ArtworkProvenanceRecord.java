package com.fuzstar.backend.ecosystem.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.LongArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "artwork_provenance_records", autoResultMap = true)
public class ArtworkProvenanceRecord {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long artworkId;
    private Integer versionNo;
    private String fileSha256;
    @TableField(typeHandler = LongArrayTypeHandler.class)
    private List<Long> wipMediaIds;
    private String note;
    private String prevHash;
    private String entryHash;
    private Long createdBy;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getArtworkId() { return artworkId; }
    public void setArtworkId(Long artworkId) { this.artworkId = artworkId; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public String getFileSha256() { return fileSha256; }
    public void setFileSha256(String fileSha256) { this.fileSha256 = fileSha256; }
    public List<Long> getWipMediaIds() { return wipMediaIds; }
    public void setWipMediaIds(List<Long> wipMediaIds) { this.wipMediaIds = wipMediaIds; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getPrevHash() { return prevHash; }
    public void setPrevHash(String prevHash) { this.prevHash = prevHash; }
    public String getEntryHash() { return entryHash; }
    public void setEntryHash(String entryHash) { this.entryHash = entryHash; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
