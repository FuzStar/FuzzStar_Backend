package com.fuzstar.backend.search;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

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
        return searchFursonas(cleanTerms(query == null ? List.of() : List.of(query)), species, limit);
    }

    @Override
    public List<Fursona> searchFursonas(List<String> expandedTerms, String species, int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        List<String> terms = cleanTerms(expandedTerms);
        int candidateLimit = terms.isEmpty() ? safe : Math.min(200, safe * 3);
        List<Fursona> rows = fursonaMapper.selectList(new LambdaQueryWrapper<Fursona>()
                .eq(Fursona::getVisibility, "PUBLIC")
                .isNull(Fursona::getDeletedAt)
                .eq(species != null && !species.isBlank(), Fursona::getSpecies, species)
                .and(!terms.isEmpty(), w -> {
                    for (int i = 0; i < terms.size(); i++) {
                        String t = terms.get(i);
                        if (i > 0) w.or();
                        w.like(Fursona::getName, t)
                                .or().like(Fursona::getSpecies, t)
                                .or().like(Fursona::getTagline, t);
                    }
                })
                .orderByDesc(Fursona::getCreatedAt)
                .last("LIMIT " + candidateLimit));
        if (terms.isEmpty() || rows == null) {
            return rows == null ? List.of() : rows;
        }
        return rows.stream()
                .sorted(Comparator.<Fursona>comparingInt(f -> relevanceScore(terms, f.getName(), f.getSpecies(), f.getTagline())).reversed()
                        .thenComparing(Fursona::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(safe)
                .toList();
    }

    @Override
    public List<Artwork> searchArtworks(String query, String kind, int limit) {
        return searchArtworks(cleanTerms(query == null ? List.of() : List.of(query)), kind, limit);
    }

    @Override
    public List<Artwork> searchArtworks(List<String> expandedTerms, String kind, int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        List<String> terms = cleanTerms(expandedTerms);
        int candidateLimit = terms.isEmpty() ? safe : Math.min(200, safe * 3);
        List<Artwork> rows = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .eq(kind != null && !kind.isBlank(), Artwork::getKind, kind)
                .and(!terms.isEmpty(), w -> {
                    for (int i = 0; i < terms.size(); i++) {
                        String t = terms.get(i);
                        if (i > 0) w.or();
                        w.like(Artwork::getTitle, t)
                                .or().like(Artwork::getDescription, t);
                    }
                })
                .orderByDesc(Artwork::getPublishedAt)
                .last("LIMIT " + candidateLimit));
        if (terms.isEmpty() || rows == null) {
            return rows == null ? List.of() : rows;
        }
        return rows.stream()
                .sorted(Comparator.<Artwork>comparingInt(a -> relevanceScore(terms, a.getTitle(),
                                a.getTags() == null ? "" : String.join(" ", a.getTags()), a.getDescription())
                                + Math.min(20, (a.getLikeCount() == null ? 0 : a.getLikeCount())))
                        .reversed()
                        .thenComparing(Artwork::getPublishedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(safe)
                .toList();
    }

    @Override
    public List<Convention> searchConventions(String query, String city, int limit) {
        return searchConventions(cleanTerms(query == null ? List.of() : List.of(query)), city, limit);
    }

    @Override
    public List<Convention> searchConventions(List<String> expandedTerms, String city, int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        List<String> terms = cleanTerms(expandedTerms);
        int candidateLimit = terms.isEmpty() ? safe : Math.min(200, safe * 3);
        List<Convention> rows = conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getStatus, "PUBLISHED")
                .eq(city != null && !city.isBlank(), Convention::getCity, city)
                .and(!terms.isEmpty(), w -> {
                    for (int i = 0; i < terms.size(); i++) {
                        String t = terms.get(i);
                        if (i > 0) w.or();
                        w.like(Convention::getName, t)
                                .or().like(Convention::getCity, t)
                                .or().like(Convention::getSummary, t);
                    }
                })
                .orderByDesc(Convention::getStartDate)
                .last("LIMIT " + candidateLimit));
        if (terms.isEmpty() || rows == null) {
            return rows == null ? List.of() : rows;
        }
        return rows.stream()
                .sorted(Comparator.<Convention>comparingInt(c -> relevanceScore(terms, c.getName(), c.getCity(), c.getSummary())).reversed()
                        .thenComparing(Convention::getStartDate, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(safe)
                .toList();
    }

    private static List<String> cleanTerms(List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        return raw.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .distinct()
                .limit(12)
                .toList();
    }

    private static int relevanceScore(List<String> terms, String primary, String secondary, String body) {
        String p = primary == null ? "" : primary.toLowerCase(Locale.ROOT);
        String s = secondary == null ? "" : secondary.toLowerCase(Locale.ROOT);
        String b = body == null ? "" : body.toLowerCase(Locale.ROOT);
        int best = 0;
        for (int i = 0; i < terms.size(); i++) {
            String t = terms.get(i).toLowerCase(Locale.ROOT);
            int synonymWeight = (i == 0) ? 10 : 0; // original query slightly outranks expanded alias
            int score = 0;
            if (p.equals(t)) score = 100 + synonymWeight;
            else if (p.startsWith(t)) score = 70 + synonymWeight;
            else if (p.contains(t)) score = 45 + synonymWeight;
            else if (s.contains(t)) score = 30 + synonymWeight;
            else if (b.contains(t)) score = 15 + synonymWeight;
            if (score > best) best = score;
        }
        return best;
    }
}
