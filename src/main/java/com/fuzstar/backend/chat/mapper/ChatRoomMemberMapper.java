package com.fuzstar.backend.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.chat.model.ChatRoomMember;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatRoomMemberMapper extends BaseMapper<ChatRoomMember> {
}
