package com.fuzzstar.backend.module.feed.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzzstar.backend.module.feed.entity.PostEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

public interface PostMapper extends BaseMapper<PostEntity> {

    /**
     * 热门动态：窗口内点赞与评论加权求和。
     * 先在派生表里算分并用 (score, id) 双键游标过滤取 id，主表字段由调用方回查。
     * SQL 为 MySQL/MariaDB 公共语法。
     */
    @Select("SELECT h.id AS id, h.score AS score FROM ("
            + " SELECT p.id AS id, COALESCE(l.c, 0) * #{likeWeight} + COALESCE(cc.c, 0) * #{commentWeight} AS score"
            + " FROM t_post p"
            + " LEFT JOIN (SELECT target_id AS tid, COUNT(*) AS c FROM t_like WHERE target_type = 1 GROUP BY target_id) l ON l.tid = p.id"
            + " LEFT JOIN (SELECT post_id AS tid, COUNT(*) AS c FROM t_comment WHERE status = 0 GROUP BY post_id) cc ON cc.tid = p.id"
            + " WHERE p.status = 0 AND p.visibility = 0 AND p.created_at >= NOW() - INTERVAL #{days} DAY"
            + ") h"
            + " WHERE (#{cursorScore} <= 0 OR h.score < #{cursorScore} OR (h.score = #{cursorScore} AND h.id < #{cursorId}))"
            + " ORDER BY h.score DESC, h.id DESC"
            + " LIMIT #{limit}")
    List<Map<String, Object>> selectHotPostIds(@Param("days") int days,
                                               @Param("likeWeight") int likeWeight,
                                               @Param("commentWeight") int commentWeight,
                                               @Param("cursorScore") long cursorScore,
                                               @Param("cursorId") long cursorId,
                                               @Param("limit") int limit);
}
