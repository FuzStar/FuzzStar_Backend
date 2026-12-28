package com.fuzstar.backend.dm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.dm.model.DmMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface DmMessageMapper extends BaseMapper<DmMessage> {

    @Select("SELECT * FROM dm_messages WHERE id = #{id}")
    DmMessage findById(@Param("id") Long id);

    @Select("SELECT * FROM dm_messages WHERE conversation_id = #{conversationId} AND id < #{beforeId} ORDER BY id DESC LIMIT #{limit}")
    List<DmMessage> listBefore(@Param("conversationId") Long conversationId,
                               @Param("beforeId") Long beforeId,
                               @Param("limit") int limit);

    @Update("UPDATE dm_messages SET status = 'RECALLED' WHERE id = #{id} AND sender_id = #{senderId} " +
            "AND status = 'NORMAL' AND created_at >= #{since}")
    int recall(@Param("id") Long id, @Param("senderId") Long senderId, @Param("since") OffsetDateTime since);

    @Update("UPDATE dm_messages SET status = CASE WHEN sender_id = #{userId} " +
            "THEN 'DELETED_BY_SENDER' ELSE 'DELETED_BY_RECEIVER' END " +
            "WHERE id = #{id} AND conversation_id = #{conversationId} " +
            "AND status = 'NORMAL' AND sender_id <> #{userId}")
    int deleteForUser(@Param("id") Long id, @Param("conversationId") Long conversationId, @Param("userId") Long userId);

    @Update("UPDATE dm_messages SET read_at = NOW() WHERE id = #{messageId} AND read_at IS NULL")
    int markRead(@Param("messageId") Long messageId);

    @Select("SELECT COUNT(*) FROM dm_messages WHERE conversation_id = #{conversationId} " +
            "AND sender_id <> #{userId} AND status = 'NORMAL' " +
            "AND (CAST(#{afterId} AS BIGINT) IS NULL OR id > CAST(#{afterId} AS BIGINT))")
    long countUnread(@Param("conversationId") Long conversationId,
                     @Param("userId") Long userId,
                     @Param("afterId") Long afterId);

    @Select("SELECT MAX(id) FROM dm_messages WHERE conversation_id = #{conversationId}")
    Long maxMessageId(@Param("conversationId") Long conversationId);
}
