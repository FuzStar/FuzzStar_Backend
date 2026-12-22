package com.fuzstar.backend.culture;

import com.fuzstar.backend.taxonomy.mapper.SpeciesNodeMapper;
import com.fuzstar.backend.taxonomy.mapper.TagAliasMapper;
import com.fuzstar.backend.taxonomy.model.TagAlias;
import com.fuzstar.backend.taxonomy.service.TaxonomyService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CultureAndCommunityFeatureTest {

    @Test
    void taxonomyNormalizeTagsShouldMapAliasesAndDeduplicate() {
        TagAliasMapper aliasMapper = mock(TagAliasMapper.class);
        TagAlias a1 = new TagAlias();
        a1.setAlias("狐");
        a1.setCanonicalTag("fox");
        TagAlias a2 = new TagAlias();
        a2.setAlias("red_fox");
        a2.setCanonicalTag("fox");
        when(aliasMapper.selectList(any())).thenReturn(List.of(a1, a2));

        TaxonomyService svc = new TaxonomyService(mock(SpeciesNodeMapper.class), aliasMapper);
        List<String> out = svc.normalizeTags(List.of("狐", "red_fox", "FOX", "wolf", " "));
        assertThat(out).containsExactly("fox", "wolf");
    }
}
