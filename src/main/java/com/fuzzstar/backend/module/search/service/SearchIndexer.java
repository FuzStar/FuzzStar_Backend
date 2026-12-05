package com.fuzzstar.backend.module.search.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.fuzzstar.backend.common.properties.SearchProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 全文搜索索引同步。写库事务提交后才写 ES，失败只记 WARN 不阻断业务——
 * ES 挂掉时社区功能照常，仅搜索不可用；索引缺失时下次写入前自动补建。
 */
@Component
public class SearchIndexer {

    private static final Logger log = LoggerFactory.getLogger(SearchIndexer.class);

    private final ObjectProvider<ElasticsearchClient> clientProvider;
    private final SearchProperties props;
    private final AtomicBoolean indicesReady = new AtomicBoolean(false);

    public SearchIndexer(ObjectProvider<ElasticsearchClient> clientProvider, SearchProperties props) {
        this.clientProvider = clientProvider;
        this.props = props;
    }

    @PostConstruct
    void check() {
        if (props.on() && clientProvider.getIfAvailable() == null) {
            log.warn("搜索已启用但 ES 客户端未装配，请检查 fuzstar.search 配置");
        }
    }

    public void indexTopic(long id, long sectionId, long authorId, String authorName,
                           String title, String content, List<String> tags, LocalDateTime createdAt) {
        if (!props.on()) {
            return;
        }
        Map<String, Object> doc = Map.ofEntries(
                Map.entry("sectionId", sectionId),
                Map.entry("authorId", authorId),
                Map.entry("authorName", authorName == null ? "" : authorName),
                Map.entry("title", title == null ? "" : title),
                Map.entry("content", content == null ? "" : content),
                Map.entry("tags", tags == null ? List.of() : tags),
                Map.entry("createdAt", time(createdAt)));
        submit(() -> {
            ElasticsearchClient client = requireClient();
            client.index(i -> i.index(props.prefix() + "_topic").id(String.valueOf(id)).document(doc));
        });
    }

    public void deleteTopic(long id) {
        delete(props.prefix() + "_topic", id);
    }

    public void indexReply(long id, long topicId, long sectionId, int floorNo, long authorId,
                           String authorName, String content, LocalDateTime createdAt) {
        if (!props.on()) {
            return;
        }
        Map<String, Object> doc = Map.ofEntries(
                Map.entry("topicId", topicId),
                Map.entry("sectionId", sectionId),
                Map.entry("floorNo", floorNo),
                Map.entry("authorId", authorId),
                Map.entry("authorName", authorName == null ? "" : authorName),
                Map.entry("content", content == null ? "" : content),
                Map.entry("createdAt", time(createdAt)));
        submit(() -> {
            ElasticsearchClient client = requireClient();
            client.index(i -> i.index(props.prefix() + "_reply").id(String.valueOf(id)).document(doc));
        });
    }

    public void deleteReply(long id) {
        delete(props.prefix() + "_reply", id);
    }

    public void indexPost(long id, long authorId, String authorName,
                          String content, LocalDateTime createdAt) {
        if (!props.on()) {
            return;
        }
        Map<String, Object> doc = Map.of(
                "authorId", authorId,
                "authorName", authorName == null ? "" : authorName,
                "content", content == null ? "" : content,
                "createdAt", time(createdAt));
        submit(() -> {
            ElasticsearchClient client = requireClient();
            client.index(i -> i.index(props.prefix() + "_post").id(String.valueOf(id)).document(doc));
        });
    }

    public void deletePost(long id) {
        delete(props.prefix() + "_post", id);
    }

    private void delete(String index, long id) {
        if (!props.on()) {
            return;
        }
        submit(() -> {
            ElasticsearchClient client = requireClient();
            client.delete(d -> d.index(index).id(String.valueOf(id)));
        });
    }

    /** ES 客户端调用带受检异常，用专用任务接口承接，统一由安全包装兜住 */
    @FunctionalInterface
    private interface EsTask {
        void run() throws Exception;
    }

    private void submit(EsTask job) {
        Runnable safe = () -> {
            try {
                ElasticsearchClient client = requireClient();
                ensureIndices(client);
                job.run();
            } catch (Exception e) {
                // ES 不可用不影响主业务，仅影响搜索新鲜度
                log.warn("搜索索引同步失败（不影响业务写入）: {}", e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    safe.run();
                }
            });
        } else {
            safe.run();
        }
    }

    /** 索引缺失时按配置的分析器补建，成功一次后进程内不再重复检查 */
    private void ensureIndices(ElasticsearchClient client) throws Exception {
        if (indicesReady.get()) {
            return;
        }
        String analyzer = props.analyzerName();
        createIfAbsent(client, props.prefix() + "_topic", Map.of(
                "title", Map.of("type", "text", "analyzer", analyzer),
                "content", Map.of("type", "text", "analyzer", analyzer),
                "tags", Map.of("type", "keyword"),
                "sectionId", Map.of("type", "long"),
                "authorId", Map.of("type", "long"),
                "authorName", Map.of("type", "keyword"),
                "createdAt", Map.of("type", "date")));
        createIfAbsent(client, props.prefix() + "_reply", Map.of(
                "content", Map.of("type", "text", "analyzer", analyzer),
                "topicId", Map.of("type", "long"),
                "sectionId", Map.of("type", "long"),
                "floorNo", Map.of("type", "integer"),
                "authorId", Map.of("type", "long"),
                "authorName", Map.of("type", "keyword"),
                "createdAt", Map.of("type", "date")));
        createIfAbsent(client, props.prefix() + "_post", Map.of(
                "content", Map.of("type", "text", "analyzer", analyzer),
                "authorId", Map.of("type", "long"),
                "authorName", Map.of("type", "keyword"),
                "createdAt", Map.of("type", "date")));
        indicesReady.set(true);
    }

    private void createIfAbsent(ElasticsearchClient client, String index,
                                Map<String, Map<String, String>> fields) throws Exception {
        boolean exists = client.indices().exists(e -> e.index(index)).value();
        if (exists) {
            return;
        }
        client.indices().create(c -> c.index(index).mappings(m -> {
            for (Map.Entry<String, Map<String, String>> field : fields.entrySet()) {
                Map<String, String> spec = field.getValue();
                m.properties(field.getKey(), p -> {
                    if ("text".equals(spec.get("type"))) {
                        return p.text(t -> t.analyzer(spec.get("analyzer")));
                    }
                    return switch (spec.get("type")) {
                        case "keyword" -> p.keyword(k -> k);
                        case "long" -> p.long_(l -> l);
                        case "integer" -> p.integer(li -> li);
                        default -> p.date(d -> d);
                    };
                });
            }
            return m;
        }));
    }

    private ElasticsearchClient requireClient() {
        ElasticsearchClient client = clientProvider.getIfAvailable();
        if (client == null) {
            throw new IllegalStateException("搜索客户端未装配");
        }
        return client;
    }

    /** ES date 字段直接吃 ISO 字符串，空值兜底为当前时间（仅索引展示用途） */
    private String time(LocalDateTime time) {
        return (time == null ? LocalDateTime.now() : time).toString();
    }
}
