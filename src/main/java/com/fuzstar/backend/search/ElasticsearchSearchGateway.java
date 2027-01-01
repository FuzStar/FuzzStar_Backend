package com.fuzstar.backend.search;

import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.model.Artwork;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Reserved Elasticsearch SPI adapter. Falls back to PostgresSearchGateway when no ES cluster client is wired
 * so switching `search.provider=ELASTICSEARCH` never causes an empty-search outage.
 */
@Component
public class ElasticsearchSearchGateway implements SearchEngineGateway {
    private static final Logger log = LoggerFactory.getLogger(ElasticsearchSearchGateway.class);

    @Autowired(required = false)
    private PostgresSearchGateway postgresFallback;

    @Override
    public String providerName() {
        return "ELASTICSEARCH";
    }

    @Override
    public List<Fursona> searchFursonas(String query, String species, int limit) {
        log.warn("Elasticsearch client not wired; falling back to POSTGRES for fursona query={}", query);
        return postgresFallback != null ? postgresFallback.searchFursonas(query, species, limit) : List.of();
    }

    @Override
    public List<Artwork> searchArtworks(String query, String kind, int limit) {
        log.warn("Elasticsearch client not wired; falling back to POSTGRES for artwork query={}", query);
        return postgresFallback != null ? postgresFallback.searchArtworks(query, kind, limit) : List.of();
    }

    @Override
    public List<Convention> searchConventions(String query, String city, int limit) {
        log.warn("Elasticsearch client not wired; falling back to POSTGRES for convention query={}", query);
        return postgresFallback != null ? postgresFallback.searchConventions(query, city, limit) : List.of();
    }

    @Override
    public List<Fursona> searchFursonas(List<String> expandedTerms, String species, int limit) {
        return postgresFallback != null ? postgresFallback.searchFursonas(expandedTerms, species, limit) : List.of();
    }

    @Override
    public List<Artwork> searchArtworks(List<String> expandedTerms, String kind, int limit) {
        return postgresFallback != null ? postgresFallback.searchArtworks(expandedTerms, kind, limit) : List.of();
    }

    @Override
    public List<Convention> searchConventions(List<String> expandedTerms, String city, int limit) {
        return postgresFallback != null ? postgresFallback.searchConventions(expandedTerms, city, limit) : List.of();
    }
}
