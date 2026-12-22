package com.fuzstar.backend.gallery.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ArtworkMapper extends BaseMapper<Artwork> {
}
