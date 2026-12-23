package com.fuzstar.backend.taxonomy.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.taxonomy.mapper.SpeciesNodeMapper;
import com.fuzstar.backend.taxonomy.mapper.TagAliasMapper;
import com.fuzstar.backend.taxonomy.model.SpeciesNode;
import com.fuzstar.backend.taxonomy.model.TagAlias;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class TaxonomyService {

    private final SpeciesNodeMapper speciesMapper;
    private final TagAliasMapper tagAliasMapper;

    public TaxonomyService(SpeciesNodeMapper speciesMapper, TagAliasMapper tagAliasMapper) {
        this.speciesMapper = speciesMapper;
        this.tagAliasMapper = tagAliasMapper;
    }

    public List<SpeciesNode> listSpecies(boolean includeDisabled) {
        return speciesMapper.selectList(new LambdaQueryWrapper<SpeciesNode>()
                .eq(!includeDisabled, SpeciesNode::getEnabled, true)
                .orderByAsc(SpeciesNode::getName));
    }

    public SpeciesNode createSpecies(String slug, String name, Long parentId, List<String> aliases, String description) {
        String cleanSlug = slug.trim().toLowerCase(Locale.ROOT);
        if (!cleanSlug.matches("^[a-z0-9_-]{2,80}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid species slug");
        }
        String cleanName = name.trim();
        if (cleanName.isEmpty() || cleanName.length() > 80) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid species name");
        }
        List<String> cleanAliases = aliases == null ? List.of() : aliases.stream()
                .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        if (cleanAliases.size() > 20 || cleanAliases.stream().anyMatch(a -> a.length() > 64)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid species aliases");
        }
        String cleanDescription = description == null ? "" : description.trim();
        if (cleanDescription.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Species description too long");
        }
        SpeciesNode node = new SpeciesNode();
        node.setSlug(cleanSlug);
        node.setName(cleanName);
        node.setParentId(parentId);
        node.setAliases(cleanAliases);
        node.setDescription(cleanDescription);
        node.setEnabled(true);
        node.setCreatedAt(OffsetDateTime.now());
        speciesMapper.insert(node);
        return node;
    }

    public List<TagAlias> listAliases() {
        return tagAliasMapper.selectList(new LambdaQueryWrapper<TagAlias>()
                .orderByAsc(TagAlias::getAlias));
    }

    public TagAlias upsertAlias(String alias, String canonicalTag) {
        String cleanAlias = alias.trim().toLowerCase(Locale.ROOT);
        String cleanCanonical = canonicalTag.trim().toLowerCase(Locale.ROOT);
        if (cleanAlias.isEmpty() || cleanCanonical.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Alias and canonicalTag must not be blank");
        }
        if (cleanAlias.length() > 64 || cleanCanonical.length() > 64) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Alias and canonicalTag must be at most 64 characters");
        }
        TagAlias existing = tagAliasMapper.selectOne(new LambdaQueryWrapper<TagAlias>()
                .eq(TagAlias::getAlias, cleanAlias));
        if (existing != null) {
            existing.setCanonicalTag(cleanCanonical);
            tagAliasMapper.updateById(existing);
            return existing;
        }
        TagAlias ta = new TagAlias();
        ta.setAlias(cleanAlias);
        ta.setCanonicalTag(cleanCanonical);
        ta.setCreatedAt(OffsetDateTime.now());
        tagAliasMapper.insert(ta);
        return ta;
    }

    public List<String> normalizeTags(List<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return List.of();
        }
        if (rawTags.size() > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tags to normalize");
        }
        Map<String, String> aliasMap = new HashMap<>();
        for (TagAlias ta : listAliases()) {
            aliasMap.put(ta.getAlias().toLowerCase(Locale.ROOT), ta.getCanonicalTag());
        }
        List<String> normalized = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String t : rawTags) {
            if (t == null || t.isBlank()) continue;
            if (t.length() > 64) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Tag too long");
            }
            String key = t.trim().toLowerCase(Locale.ROOT);
            String mapped = aliasMap.getOrDefault(key, key);
            if (seen.add(mapped)) {
                normalized.add(mapped);
            }
        }
        return normalized;
    }
}
