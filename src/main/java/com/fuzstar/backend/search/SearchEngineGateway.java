package com.fuzstar.backend.search;

import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.model.Artwork;

import java.util.List;

/**
 * Pluggable search engine SPI (active: POSTGRES with synonym expansion & relevance ranking; reserved: ELASTICSEARCH).
 */
public interface SearchEngineGateway {
    String providerName();
    List<Fursona> searchFursonas(String query, String species, int limit);
    List<Artwork> searchArtworks(String query, String kind, int limit);
    List<Convention> searchConventions(String query, String city, int limit);

    default List<Fursona> searchFursonas(List<String> expandedTerms, String species, int limit) {
        String primary = (expandedTerms == null || expandedTerms.isEmpty()) ? "" : expandedTerms.get(0);
        return searchFursonas(primary, species, limit);
    }

    default List<Artwork> searchArtworks(List<String> expandedTerms, String kind, int limit) {
        String primary = (expandedTerms == null || expandedTerms.isEmpty()) ? "" : expandedTerms.get(0);
        return searchArtworks(primary, kind, limit);
    }

    default List<Convention> searchConventions(List<String> expandedTerms, String city, int limit) {
        String primary = (expandedTerms == null || expandedTerms.isEmpty()) ? "" : expandedTerms.get(0);
        return searchConventions(primary, city, limit);
    }
}
