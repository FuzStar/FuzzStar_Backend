package com.fuzstar.backend.media.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.media.model.MediaAsset;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;

@Mapper
public interface MediaAssetMapper extends BaseMapper<MediaAsset> {
    @Select("SELECT COUNT(*) FROM media_assets WHERE owner_user_id = #{userId} AND created_at >= #{since} AND deleted_at IS NULL")
    long countUploadedSince(@Param("userId") Long userId, @Param("since") OffsetDateTime since);

    @Select("SELECT COALESCE(SUM(size_bytes), 0) FROM media_assets WHERE owner_user_id = #{userId} AND deleted_at IS NULL")
    long sumTotalBytes(@Param("userId") Long userId);
}
