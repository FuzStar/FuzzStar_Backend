package com.fuzstar.backend.dm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.dm.model.DmConversationHide;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DmConversationHideMapper extends BaseMapper<DmConversationHide> {

    @Insert("INSERT INTO dm_conversation_hides (user_id, conversation_id, hidden_at, last_read_message_id) " +
            "VALUES (#{userId}, #{conversationId}, NOW(), #{lastReadMessageId}) " +
            "ON CONFLICT (user_id, conversation_id) DO UPDATE SET hidden_at = NOW(), " +
            "last_read_message_id = GREATEST(COALESCE(dm_conversation_hides.last_read_message_id, 0), " +
            "COALESCE(EXCLUDED.last_read_message_id, 0))")
    int upsert(@Param("userId") Long userId,
               @Param("conversationId") Long conversationId,
               @Param("lastReadMessageId") Long lastReadMessageId);

    @Select("SELECT * FROM dm_conversation_hides WHERE user_id = #{userId} AND conversation_id = #{conversationId}")
    DmConversationHide find(@Param("userId") Long userId, @Param("conversationId") Long conversationId);
}
