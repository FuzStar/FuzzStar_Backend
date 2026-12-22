package com.fuzstar.backend.search;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SearchService {

    private final DynamicConfigService configService;
    private final Map<String, SearchEngineGateway> gateways;

    public SearchService(DynamicConfigService configService, List<SearchEngineGateway> gatewayList) {
        this.configService = configService;
        this.gateways = gatewayList.stream()
                .collect(Collectors.toMap(g -> g.providerName().toUpperCase(), Function.identity()));
    }

    public SearchEngineGateway activeGateway() {
        String provider = configService.getString("search.provider").trim().toUpperCase();
        return gateways.getOrDefault(provider, gateways.get("POSTGRES"));
    }

    public Map<String, Object> searchAll(String query, String species, String kind, String city, int limit) {
        int safeLimit = Math.max(1, Math.min(50, limit));
        SearchEngineGateway gw = activeGateway();
        return Map.of(
                "provider", gw.providerName(),
                "fursonas", gw.searchFursonas(query, species, safeLimit),
                "artworks", gw.searchArtworks(query, kind, safeLimit),
                "conventions", gw.searchConventions(query, city, safeLimit)
        );
    }
}
