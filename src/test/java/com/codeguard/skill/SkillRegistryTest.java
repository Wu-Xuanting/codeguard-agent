package com.codeguard.skill;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SkillRegistryTest {

    @Test
    void registry_shouldLoadFourSkillMetadataWithoutLeakingBodyInCatalog() {
        SkillRegistry registry = new SkillRegistry();

        List<ReviewSkillMeta> metas = registry.listMetadata();
        assertThat(metas).hasSize(4);
        assertThat(metas).extracting(ReviewSkillMeta::id)
                .containsExactly(
                        "java-concurrency-tx",
                        "web-security-auth",
                        "sql-index-injection",
                        "exception-resource-leak"
                );

        String catalog = registry.formatCatalogForPrompt();
        assertThat(catalog).contains("java-concurrency-tx");
        assertThat(catalog).doesNotContain("rollbackFor = Exception.class");
    }

    @Test
    void registry_shouldLoadFullSkillBodyOnDemand() {
        SkillRegistry registry = new SkillRegistry();
        SkillLookupTool lookupTool = new SkillLookupTool(registry);

        String loaded = lookupTool.loadReviewSkill("java-concurrency-tx");
        assertThat(loaded).contains("Spring `@Transactional`");
        assertThat(loaded).contains("rollbackFor = Exception.class");

        String missing = lookupTool.loadReviewSkill("non-existent");
        assertThat(missing).startsWith("ERROR: Unknown skillId");
    }
}
