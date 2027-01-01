package com.fuzstar.backend.search;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.search.synonym.service.SearchSynonymService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SearchService {

    private final DynamicConfigService configService;
    private final Map<String, SearchEngineGateway> gateways;
    @Autowired(required = false)
    private SearchSynonymService synonymService;

    public SearchService(DynamicConfigService configService, List<SearchEngineGateway> gatewayList) {
        this.configService = configService;
        this.gateways = gatewayList.stream()
                .collect(Collectors.toMap(g -> g.providerName().toUpperCase(Locale.ROOT), Function.identity()));
    }

    public SearchEngineGateway activeGateway() {
        String raw = configService.getString("search.provider");
        String provider = raw == null ? "POSTGRES" : raw.trim().toUpperCase(Locale.ROOT);
        if ("PG_FTS_TRGM".equals(provider) || "DB_LIKE".equals(provider)) {
            provider = "POSTGRES";
        }
        return gateways.getOrDefault(provider, gateways.get("POSTGRES"));
    }

    public Map<String, Object> searchAll(String query, String species, String kind, String city, int limit) {
        int safeLimit = Math.max(1, Math.min(50, limit));
        SearchEngineGateway gw = activeGateway();
        List<String> expandedTerms = expandTerms(query);
        if (synonymService != null && !expandedTerms.isEmpty()) {
            return Map.of(
                    "provider", gw.providerName(),
                    "expandedTerms", expandedTerms,
                    "fursonas", gw.searchFursonas(expandedTerms, species, safeLimit),
                    "artworks", gw.searchArtworks(expandedTerms, kind, safeLimit),
                    "conventions", gw.searchConventions(expandedTerms, city, safeLimit)
            );
        }
        return Map.of(
                "provider", gw.providerName(),
                "expandedTerms", expandedTerms,
                "fursonas", gw.searchFursonas(query, species, safeLimit),
                "artworks", gw.searchArtworks(query, kind, safeLimit),
                "conventions", gw.searchConventions(query, city, safeLimit)
        );
    }

    private List<String> expandTerms(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        if (synonymService != null) {
            return synonymService.expandQuery(query);
        }
        return List.of(query.trim());
    }
}
