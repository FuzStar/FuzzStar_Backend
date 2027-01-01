package com.fuzstar.backend.gallery.coauthor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.gallery.coauthor.model.ArtworkCoauthor;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ArtworkCollabCreditMapper extends BaseMapper<ArtworkCoauthor> {
}
