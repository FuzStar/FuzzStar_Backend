package com.fuzstar.backend.search.synonym.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.search.synonym.mapper.SearchSynonymMapper;
import com.fuzstar.backend.search.synonym.model.SearchSynonym;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class SearchSynonymService {

    private final SearchSynonymMapper mapper;
    private final DynamicConfigService configService;

    public SearchSynonymService(SearchSynonymMapper mapper, DynamicConfigService configService) {
        this.mapper = mapper;
        this.configService = configService;
    }

    public List<String> expandQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        String q = rawQuery.trim();
        Set<String> expanded = new LinkedHashSet<>();
        expanded.add(q);
        if (!configService.getBoolean("search.synonyms.enabled", true)) {
            return List.copyOf(expanded);
        }
        String qLower = q.toLowerCase();
        for (SearchSynonym syn : mapper.selectList(new LambdaQueryWrapper<SearchSynonym>()
                .eq(SearchSynonym::getEnabled, true))) {
            boolean match = syn.getCanonicalTerm().toLowerCase().equals(qLower);
            if (!match && syn.getAliases() != null) {
                for (String a : syn.getAliases()) {
                    if (a != null && a.toLowerCase().equals(qLower)) {
                        match = true;
                        break;
                    }
                }
            }
            if (match) {
                expanded.add(syn.getCanonicalTerm());
                if (syn.getAliases() != null) {
                    expanded.addAll(syn.getAliases());
                }
            }
        }
        return List.copyOf(expanded);
    }

    public List<SearchSynonym> listAll() {
        return mapper.selectList(new LambdaQueryWrapper<SearchSynonym>()
                .orderByAsc(SearchSynonym::getCategory)
                .orderByAsc(SearchSynonym::getCanonicalTerm));
    }

    @Transactional
    public SearchSynonym upsert(String canonicalTerm, List<String> aliases, String category, Boolean enabled) {
        if (canonicalTerm == null || canonicalTerm.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "canonicalTerm is required");
        }
        String key = canonicalTerm.trim();
        OffsetDateTime now = OffsetDateTime.now();
        SearchSynonym existing = mapper.selectOne(new LambdaQueryWrapper<SearchSynonym>()
                .eq(SearchSynonym::getCanonicalTerm, key));
        if (existing != null) {
            existing.setAliases(aliases == null ? List.of() : aliases);
            if (category != null && !category.isBlank()) {
                existing.setCategory(category.trim().toUpperCase());
            }
            if (enabled != null) {
                existing.setEnabled(enabled);
            }
            existing.setUpdatedAt(now);
            mapper.updateById(existing);
            return existing;
        }
        SearchSynonym syn = new SearchSynonym();
        syn.setCanonicalTerm(key);
        syn.setAliases(aliases == null ? List.of() : aliases);
        syn.setCategory((category == null || category.isBlank()) ? "GENERAL" : category.trim().toUpperCase());
        syn.setEnabled(enabled == null || enabled);
        syn.setCreatedAt(now);
        syn.setUpdatedAt(now);
        mapper.insert(syn);
        return syn;
    }

    @Transactional
    public void delete(Long id) {
        mapper.deleteById(id);
    }
}
