package com.fuzstar.backend.search;

import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.model.Artwork;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Reserved Elasticsearch SPI adapter. Switch dynamic config `search.provider=ELASTICSEARCH`
 * after wiring a Spring Data / Elasticsearch Java Client cluster in production.
 */
@Component
public class ElasticsearchSearchGateway implements SearchEngineGateway {
    private static final Logger log = LoggerFactory.getLogger(ElasticsearchSearchGateway.class);

    @Override
    public String providerName() {
        return "ELASTICSEARCH";
    }

    @Override
    public List<Fursona> searchFursonas(String query, String species, int limit) {
        log.warn("Elasticsearch SPI invoked without active ES cluster; returning empty list for query={}", query);
        return List.of();
    }

    @Override
    public List<Artwork> searchArtworks(String query, String kind, int limit) {
        log.warn("Elasticsearch SPI invoked without active ES cluster; returning empty list for query={}", query);
        return List.of();
    }

    @Override
    public List<Convention> searchConventions(String query, String city, int limit) {
        log.warn("Elasticsearch SPI invoked without active ES cluster; returning empty list for query={}", query);
        return List.of();
    }
}
