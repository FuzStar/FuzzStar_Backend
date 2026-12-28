package com.fuzstar.backend.dm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.dm.model.DmConversation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface DmConversationMapper extends BaseMapper<DmConversation> {

    @Select("SELECT * FROM dm_conversations WHERE id = #{id}")
    DmConversation findById(@Param("id") Long id);

    @Select("SELECT * FROM dm_conversations WHERE (user_a_id = #{u} AND user_b_id = #{v}) OR (user_a_id = #{v} AND user_b_id = #{u})")
    DmConversation findPair(@Param("u") Long u, @Param("v") Long v);

    @Select("SELECT COUNT(*) FROM dm_conversations WHERE intro_sender_id = #{senderId} AND created_at >= #{since}")
    long countLeadsSince(@Param("senderId") Long senderId, @Param("since") OffsetDateTime since);

    @Select("SELECT c.* FROM dm_conversations c " +
            "WHERE (c.user_a_id = #{userId} OR c.user_b_id = #{userId}) " +
            "AND NOT EXISTS (SELECT 1 FROM dm_conversation_hides h " +
            "  WHERE h.user_id = #{userId} AND h.conversation_id = c.id) " +
            "AND (#{beforeTs}::timestamptz IS NULL OR (c.last_message_at, c.id) < (#{beforeTs}::timestamptz, #{beforeId})) " +
            "ORDER BY c.last_message_at DESC, c.id DESC LIMIT #{limit}")
    List<DmConversation> listForUser(@Param("userId") Long userId,
                                     @Param("beforeTs") OffsetDateTime beforeTs,
                                     @Param("beforeId") Long beforeId,
                                     @Param("limit") int limit);

    @Update("UPDATE dm_conversations SET state = 'UNLOCKED', unlocked_reason = #{reason}, " +
            "unlocked_at = NOW(), version = version + 1, updated_at = NOW() " +
            "WHERE id = #{id} AND state = 'PENDING' AND version = #{version}")
    int unlockOptimistic(@Param("id") Long id, @Param("version") Integer version, @Param("reason") String reason);

    @Update("UPDATE dm_conversations SET last_message_at = #{at}, updated_at = #{at} WHERE id = #{id}")
    int touchLastMessage(@Param("id") Long id, @Param("at") OffsetDateTime at);
}
