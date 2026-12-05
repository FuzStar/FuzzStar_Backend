package com.fuzzstar.backend.common.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder;
import com.fuzzstar.backend.common.properties.SearchProperties;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.message.BasicHeader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * ES 客户端装配。fuzstar.search.enabled=true 且配置了地址时才创建，
 * 未启用时应用照常运行，搜索接口返回"暂不可用"，写库不受任何影响。
 */
@Configuration
@ConditionalOnProperty(prefix = "fuzstar.search", name = "enabled", havingValue = "true")
public class SearchClientConfig {

    @Bean
    public ElasticsearchClient elasticsearchClient(SearchProperties props) {
        HttpHost host;
        try {
            host = HttpHost.create(props.url());
        } catch (java.net.URISyntaxException e) {
            throw new IllegalArgumentException("fuzstar.search.url 格式不正确: " + props.url(), e);
        }
        Rest5ClientBuilder builder = Rest5Client.builder(host);
        String authorization = null;
        if (StringUtils.hasText(props.apiKey())) {
            authorization = "ApiKey " + props.apiKey().strip();
        } else if (StringUtils.hasText(props.username())) {
            String credentials = props.username().strip() + ":" + (props.password() == null ? "" : props.password());
            authorization = "Basic " + Base64.getEncoder()
                    .encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        }
        if (authorization != null) {
            builder.setDefaultHeaders(new Header[]{new BasicHeader("Authorization", authorization)});
        }
        return new ElasticsearchClient(
                new Rest5ClientTransport(builder.build(), new JacksonJsonpMapper()));
    }
}
