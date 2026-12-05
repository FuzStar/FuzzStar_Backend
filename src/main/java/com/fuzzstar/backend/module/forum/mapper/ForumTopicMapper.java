package com.fuzzstar.backend.module.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzzstar.backend.module.forum.entity.ForumTopicEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

public interface ForumTopicMapper extends BaseMapper<ForumTopicEntity> {

    /**
     * 版区热门主题：窗口内点赞与回复加权求和，置顶帖不参与。
     * 先在派生表算分并用 (score, id) 双键游标过滤取 id，主表字段由调用方回查。
     * SQL 为 MySQL/MariaDB 公共语法。
     */
    @Select("SELECT h.id AS id, h.score AS score FROM ("
            + " SELECT t.id AS id, COALESCE(l.c, 0) * #{likeWeight} + COALESCE(r.c, 0) * #{commentWeight} AS score"
            + " FROM t_forum_topic t"
            + " LEFT JOIN (SELECT target_id AS tid, COUNT(*) AS c FROM t_like WHERE target_type = 3 GROUP BY target_id) l ON l.tid = t.id"
            + " LEFT JOIN (SELECT topic_id AS tid, COUNT(*) AS c FROM t_topic_reply WHERE status = 0 GROUP BY topic_id) r ON r.tid = t.id"
            + " WHERE t.status = 0 AND t.section_id = #{sectionId} AND t.is_pinned = 0"
            + " AND t.created_at >= NOW() - INTERVAL #{days} DAY"
            + ") h"
            + " WHERE (#{cursorScore} <= 0 OR h.score < #{cursorScore} OR (h.score = #{cursorScore} AND h.id < #{cursorId}))"
            + " ORDER BY h.score DESC, h.id DESC"
            + " LIMIT #{limit}")
    List<Map<String, Object>> selectHotTopicIds(@Param("sectionId") long sectionId,
                                                @Param("days") int days,
                                                @Param("likeWeight") int likeWeight,
                                                @Param("commentWeight") int commentWeight,
                                                @Param("cursorScore") long cursorScore,
                                                @Param("cursorId") long cursorId,
                                                @Param("limit") int limit);
}
