package com.fuzstar.backend.search;

import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.model.Artwork;

import java.util.List;

/**
 * Pluggable search engine SPI (active: POSTGRES; reserved: ELASTICSEARCH).
 */
public interface SearchEngineGateway {
    String providerName();
    List<Fursona> searchFursonas(String query, String species, int limit);
    List<Artwork> searchArtworks(String query, String kind, int limit);
    List<Convention> searchConventions(String query, String city, int limit);
}
