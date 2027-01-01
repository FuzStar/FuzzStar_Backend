package com.fuzstar.backend.forum.service;

import com.fuzstar.backend.forum.model.ForumPost;
import com.fuzstar.backend.forum.model.ForumTopic;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure presentation helpers for forum topics, posts, and RSS feeds.
 * Centralizes anonymous author masking and HTML/XML escaping outside {@link ForumTopicService}.
 */
public final class ForumTopicPresenter {

    private ForumTopicPresenter() {}

    public static String renderRssXml(String title, List<Map<String, Object>> topics) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        sb.append("<rss version=\"2.0\"><channel>");
        sb.append("<title>").append(escapeXml(title)).append("</title>");
        sb.append("<description>SFW Human-Created Furry Community Forum</description>");
        for (Map<String, Object> t : topics) {
            sb.append("<item>");
            sb.append("<title>").append(escapeXml(String.valueOf(t.getOrDefault("title", "")))).append("</title>");
            sb.append("<guid>forum-topic-").append(escapeXml(String.valueOf(t.getOrDefault("id", "")))).append("</guid>");
            Object created = t.get("createdAt");
            if (created instanceof OffsetDateTime odt) {
                sb.append("<pubDate>").append(escapeXml(DateTimeFormatter.RFC_1123_DATE_TIME.format(odt))).append("</pubDate>");
            }
            sb.append("</item>");
        }
        sb.append("</channel></rss>");
        return sb.toString();
    }

    public static Map<String, Object> maskTopic(ForumTopic t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("boardId", t.getBoardId());
        boolean anon = Boolean.TRUE.equals(t.getIsAnonymous());
        m.put("isAnonymous", anon);
        m.put("authorUserId", anon ? null : t.getAuthorUserId());
        m.put("anonymousAlias", anon ? t.getAnonymousAlias() : "");
        m.put("title", t.getTitle());
        m.put("prefix", t.getPrefix());
        m.put("tags", t.getTags());
        m.put("embeddedRefsJson", t.getEmbeddedRefsJson());
        m.put("pollId", t.getPollId());
        m.put("isPinned", t.getIsPinned());
        m.put("pinScope", t.getPinScope());
        m.put("isEssence", t.getIsEssence());
        m.put("isLocked", t.getIsLocked());
        m.put("isSunk", t.getIsSunk());
        m.put("isWiki", t.getIsWiki());
        m.put("slowModeSeconds", t.getSlowModeSeconds());
        m.put("solvedPostId", t.getSolvedPostId());
        m.put("viewCount", t.getViewCount());
        m.put("replyCount", t.getReplyCount());
        m.put("likeCount", t.getLikeCount());
        m.put("lastPostNumber", t.getLastPostNumber());
        m.put("lastRepliedAt", t.getLastRepliedAt());
        m.put("createdAt", t.getCreatedAt());
        m.put("updatedAt", t.getUpdatedAt());
        return m;
    }

    public static Map<String, Object> maskPost(ForumPost p) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean deleted = p.getDeletedAt() != null;
        boolean anon = Boolean.TRUE.equals(p.getIsAnonymous());
        m.put("id", p.getId());
        m.put("topicId", p.getTopicId());
        m.put("postNumber", p.getPostNumber());
        m.put("isAnonymous", anon);
        m.put("authorUserId", (anon || deleted) ? null : p.getAuthorUserId());
        m.put("anonymousAlias", (anon && !deleted) ? p.getAnonymousAlias() : "");
        m.put("contentFormat", p.getContentFormat() == null ? ForumRichTextSanitizer.FORMAT_MARKDOWN : p.getContentFormat());
        m.put("contentMd", deleted ? "[该楼层已被删除]" : p.getContentMd());
        m.put("contentHtml", deleted ? "<p>[该楼层已被删除]</p>" : p.getContentHtml());
        m.put("replyToPostNumber", p.getReplyToPostNumber());
        m.put("quoteExcerpt", deleted ? "" : p.getQuoteExcerpt());
        m.put("likeCount", p.getLikeCount());
        m.put("isWikiEditable", p.getIsWikiEditable());
        m.put("editCount", p.getEditCount());
        m.put("lastEditedAt", p.getLastEditedAt());
        m.put("deleted", deleted);
        m.put("createdAt", p.getCreatedAt());
        return m;
    }

    public static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
