package com.fuzstar.backend.search;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PostgresSearchGateway implements SearchEngineGateway {

    private final FursonaMapper fursonaMapper;
    private final ArtworkMapper artworkMapper;
    private final ConventionMapper conventionMapper;

    public PostgresSearchGateway(FursonaMapper fursonaMapper,
                                 ArtworkMapper artworkMapper,
                                 ConventionMapper conventionMapper) {
        this.fursonaMapper = fursonaMapper;
        this.artworkMapper = artworkMapper;
        this.conventionMapper = conventionMapper;
    }

    @Override
    public String providerName() {
        return "POSTGRES";
    }

    @Override
    public List<Fursona> searchFursonas(String query, String species, int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        return fursonaMapper.selectList(new LambdaQueryWrapper<Fursona>()
                .eq(Fursona::getVisibility, "PUBLIC")
                .isNull(Fursona::getDeletedAt)
                .eq(species != null && !species.isBlank(), Fursona::getSpecies, species)
                .and(query != null && !query.isBlank(), w -> w.like(Fursona::getName, query)
                        .or().like(Fursona::getSpecies, query)
                        .or().like(Fursona::getTagline, query))
                .orderByDesc(Fursona::getCreatedAt)
                .last("LIMIT " + safe));
    }

    @Override
    public List<Artwork> searchArtworks(String query, String kind, int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        return artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .eq(kind != null && !kind.isBlank(), Artwork::getKind, kind)
                .and(query != null && !query.isBlank(), w -> w.like(Artwork::getTitle, query)
                        .or().like(Artwork::getDescription, query))
                .orderByDesc(Artwork::getPublishedAt)
                .last("LIMIT " + safe));
    }

    @Override
    public List<Convention> searchConventions(String query, String city, int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        return conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getStatus, "PUBLISHED")
                .eq(city != null && !city.isBlank(), Convention::getCity, city)
                .and(query != null && !query.isBlank(), w -> w.like(Convention::getName, query)
                        .or().like(Convention::getCity, query)
                        .or().like(Convention::getSummary, query))
                .orderByDesc(Convention::getStartDate)
                .last("LIMIT " + safe));
    }
}
