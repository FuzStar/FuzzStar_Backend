package com.fuzstar.backend.social.mapper;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ArtworkInteractionMapper {

    @Insert("INSERT INTO artwork_likes (user_id, artwork_id) VALUES (#{userId}, #{artworkId}) ON CONFLICT DO NOTHING")
    int insertLike(@Param("userId") Long userId, @Param("artworkId") Long artworkId);

    @Delete("DELETE FROM artwork_likes WHERE user_id = #{userId} AND artwork_id = #{artworkId}")
    int deleteLike(@Param("userId") Long userId, @Param("artworkId") Long artworkId);

    @Update("UPDATE artworks SET like_count = GREATEST(0, like_count + #{delta}) WHERE id = #{artworkId}")
    int adjustLikeCount(@Param("artworkId") Long artworkId, @Param("delta") int delta);

    @Insert("INSERT INTO artwork_bookmarks (user_id, artwork_id) VALUES (#{userId}, #{artworkId}) ON CONFLICT DO NOTHING")
    int insertBookmark(@Param("userId") Long userId, @Param("artworkId") Long artworkId);

    @Delete("DELETE FROM artwork_bookmarks WHERE user_id = #{userId} AND artwork_id = #{artworkId}")
    int deleteBookmark(@Param("userId") Long userId, @Param("artworkId") Long artworkId);

    @Update("UPDATE artworks SET bookmark_count = GREATEST(0, bookmark_count + #{delta}) WHERE id = #{artworkId}")
    int adjustBookmarkCount(@Param("artworkId") Long artworkId, @Param("delta") int delta);

    @Select("SELECT artwork_id FROM artwork_bookmarks WHERE user_id = #{userId} ORDER BY created_at DESC LIMIT #{limit}")
    List<Long> findBookmarkedArtworkIds(@Param("userId") Long userId, @Param("limit") int limit);

    @Update("UPDATE artworks SET comment_count = GREATEST(0, comment_count + #{delta}) WHERE id = #{artworkId}")
    int adjustCommentCount(@Param("artworkId") Long artworkId, @Param("delta") int delta);
}
