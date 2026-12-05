package com.fuzzstar.backend.module.search.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.search.HighlightField;
import co.elastic.clients.util.NamedValue;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.SearchProperties;
import com.fuzzstar.backend.module.forum.entity.ForumSectionEntity;
import com.fuzzstar.backend.module.forum.mapper.ForumSectionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 全文搜索：主题、回复与动态三索引聚合查询。
 * 停用版区的主题与回复在查询侧过滤，不进结果；ES 不可用返回 50020，不影响其他功能。
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    private static final int MAX_LIMIT = 20;

    private final ObjectProvider<ElasticsearchClient> clientProvider;
    private final SearchProperties props;
    private final ForumSectionMapper sectionMapper;

    public SearchService(ObjectProvider<ElasticsearchClient> clientProvider,
                         SearchProperties props, ForumSectionMapper sectionMapper) {
        this.clientProvider = clientProvider;
        this.props = props;
        this.sectionMapper = sectionMapper;
    }

    public record TopicHit(long id, long sectionId, String title, String excerpt,
                           List<String> tags, long authorId, String authorName, double score) {
    }

    public record ReplyHit(long id, long topicId, int floorNo, String excerpt,
                           long authorId, String authorName, double score) {
    }

    public record PostHit(long id, String excerpt, long authorId, String authorName, double score) {
    }

    public record SearchResp(List<TopicHit> topics, List<ReplyHit> replies, List<PostHit> posts) {
    }

    public SearchResp search(String q, String type, Long sectionId, int limit) {
        if (!props.on()) {
            throw new BizException(ErrorCode.SEARCH_UNAVAILABLE);
        }
        ElasticsearchClient client = clientProvider.getIfAvailable();
        if (client == null) {
            throw new BizException(ErrorCode.SEARCH_UNAVAILABLE);
        }
        String text = q == null ? "" : q.strip();
        if (text.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "搜索词不能为空");
        }
        int size = Math.min(Math.max(limit, 1), MAX_LIMIT);
        List<Long> hidden = hiddenSectionIds();
        boolean wantTopic = type == null || type.isBlank() || "topic".equals(type);
        boolean wantReply = type == null || type.isBlank() || "reply".equals(type);
        boolean wantPost = type == null || type.isBlank() || "post".equals(type);

        List<TopicHit> topics = List.of();
        List<ReplyHit> replies = List.of();
        List<PostHit> posts = List.of();
        try {
            if (wantTopic) {
                topics = searchTopics(client, text, sectionId, hidden, size);
            }
            if (wantReply) {
                replies = searchReplies(client, text, sectionId, hidden, size);
            }
            if (wantPost) {
                posts = searchPosts(client, text, size);
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("搜索查询失败: {}", e.getMessage());
            throw new BizException(ErrorCode.SEARCH_UNAVAILABLE);
        }
        return new SearchResp(topics, replies, posts);
    }

    private List<TopicHit> searchTopics(ElasticsearchClient client, String text, Long sectionId,
                                        List<Long> hidden, int size) throws Exception {
        var resp = client.search(s -> s
                        .index(props.prefix() + "_topic")
                        .query(boolQuery(text, sectionId, hidden))
                        .highlight(h -> h.fields(List.of(
                                NamedValue.of("title", HighlightField.of(f -> f
                                        .fragmentSize(120).numberOfFragments(1))),
                                NamedValue.of("content", HighlightField.of(f -> f
                                        .fragmentSize(120).numberOfFragments(1))))))
                        .size(size),
                Map.class);
        List<TopicHit> hits = new ArrayList<>();
        for (var hit : resp.hits().hits()) {
            Map<String, Object> src = sourceOf(hit.source());
            if (src == null) {
                continue;
            }
            String excerpt = firstFragment(hit.highlight(), "content");
            if (excerpt == null) {
                excerpt = excerpt(String.valueOf(src.getOrDefault("content", "")));
            }
            hits.add(new TopicHit(
                    longOf(hit.id()),
                    longOf(src.get("sectionId")),
                    firstFragment(hit.highlight(), "title") != null
                            ? firstFragment(hit.highlight(), "title")
                            : String.valueOf(src.getOrDefault("title", "")),
                    excerpt,
                    src.get("tags") instanceof List<?> t ? t.stream().map(String::valueOf).toList() : List.of(),
                    longOf(src.get("authorId")),
                    String.valueOf(src.getOrDefault("authorName", "")),
                    hit.score() == null ? 0 : hit.score()));
        }
        return hits;
    }

    private List<ReplyHit> searchReplies(ElasticsearchClient client, String text, Long sectionId,
                                         List<Long> hidden, int size) throws Exception {
        var resp = client.search(s -> s
                        .index(props.prefix() + "_reply")
                        .query(boolQuery(text, sectionId, hidden))
                        .highlight(h -> h.fields(List.of(
                                NamedValue.of("content", HighlightField.of(f -> f
                                        .fragmentSize(120).numberOfFragments(1))))))
                        .size(size),
                Map.class);
        List<ReplyHit> hits = new ArrayList<>();
        for (var hit : resp.hits().hits()) {
            Map<String, Object> src = sourceOf(hit.source());
            if (src == null) {
                continue;
            }
            String excerpt = firstFragment(hit.highlight(), "content");
            if (excerpt == null) {
                excerpt = excerpt(String.valueOf(src.getOrDefault("content", "")));
            }
            hits.add(new ReplyHit(
                    longOf(hit.id()),
                    longOf(src.get("topicId")),
                    (int) longOf(src.get("floorNo")),
                    excerpt,
                    longOf(src.get("authorId")),
                    String.valueOf(src.getOrDefault("authorName", "")),
                    hit.score() == null ? 0 : hit.score()));
        }
        return hits;
    }

    private List<PostHit> searchPosts(ElasticsearchClient client, String text, int size) throws Exception {
        var resp = client.search(s -> s
                        .index(props.prefix() + "_post")
                        .query(boolQuery(text, null, List.of()))
                        .highlight(h -> h.fields(List.of(
                                NamedValue.of("content", HighlightField.of(f -> f
                                        .fragmentSize(120).numberOfFragments(1))))))
                        .size(size),
                Map.class);
        List<PostHit> hits = new ArrayList<>();
        for (var hit : resp.hits().hits()) {
            Map<String, Object> src = sourceOf(hit.source());
            if (src == null) {
                continue;
            }
            String excerpt = firstFragment(hit.highlight(), "content");
            if (excerpt == null) {
                excerpt = excerpt(String.valueOf(src.getOrDefault("content", "")));
            }
            hits.add(new PostHit(
                    longOf(hit.id()),
                    excerpt,
                    longOf(src.get("authorId")),
                    String.valueOf(src.getOrDefault("authorName", "")),
                    hit.score() == null ? 0 : hit.score()));
        }
        return hits;
    }

    /** 关键词全文匹配 + 版区过滤；停用版区直接排除 */
    private Query boolQuery(String text, Long sectionId, List<Long> hidden) {
        return Query.of(q -> q.bool(b -> {
            b.must(m -> m.multiMatch(mm -> mm.query(text).fields(List.of("title^3", "content"))));
            if (sectionId != null) {
                b.filter(f -> f.term(t -> t.field("sectionId").value(sectionId)));
            }
            if (!hidden.isEmpty()) {
                b.mustNot(mn -> mn.terms(t -> t.field("sectionId")
                        .terms(tf -> tf.value(hidden.stream()
                                .map(FieldValue::of)
                                .toList()))));
            }
            return b;
        }));
    }

    private List<Long> hiddenSectionIds() {
        return sectionMapper.selectList(new LambdaQueryWrapper<ForumSectionEntity>()
                        .eq(ForumSectionEntity::getStatus, 1))
                .stream().map(ForumSectionEntity::getId).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sourceOf(Object source) {
        return source instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private String firstFragment(Map<String, List<String>> highlight, String field) {
        List<String> fragments = highlight == null ? null : highlight.get(field);
        return fragments == null || fragments.isEmpty() ? null : fragments.get(0);
    }

    private String excerpt(String content) {
        if (content == null) {
            return "";
        }
        String plain = content.replaceAll("\\s+", " ").strip();
        return plain.length() <= 120 ? plain : plain.substring(0, 120) + "…";
    }

    private long longOf(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
