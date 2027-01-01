package com.fuzstar.backend.creator.insights;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class CreatorInsightsService {

    private final JdbcTemplate jdbcTemplate;

    public CreatorInsightsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> getMyInsights(Long userId) {
        Map<String, Object> artworkStats = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS artwork_count,
                       COALESCE(SUM(like_count), 0) AS total_likes,
                       COALESCE(SUM(bookmark_count), 0) AS total_bookmarks,
                       COALESCE(SUM(comment_count), 0) AS total_comments
                FROM artworks
                WHERE author_user_id = ? AND deleted_at IS NULL
                """, userId);
        Long fursonaCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fursonas WHERE owner_user_id = ? AND deleted_at IS NULL",
                Long.class, userId);
        Long followerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_follows WHERE followee_id = ?",
                Long.class, userId);
        Long scheduleSubCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM creator_status_subscriptions WHERE creator_id = ?",
                Long.class, userId);
        Long coauthorCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM artwork_collab_credits WHERE coauthor_user_id = ? AND status = 'ACCEPTED'",
                Long.class, userId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("artworkCount", artworkStats.get("artwork_count"));
        out.put("totalLikes", artworkStats.get("total_likes"));
        out.put("totalBookmarks", artworkStats.get("total_bookmarks"));
        out.put("totalComments", artworkStats.get("total_comments"));
        out.put("fursonaCount", fursonaCount == null ? 0L : fursonaCount);
        out.put("followerCount", followerCount == null ? 0L : followerCount);
        out.put("scheduleSubscriberCount", scheduleSubCount == null ? 0L : scheduleSubCount);
        out.put("confirmedCoauthorCount", coauthorCount == null ? 0L : coauthorCount);
        return out;
    }
}
