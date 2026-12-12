package com.booki.agent;

import com.booki.domain.SkillKey;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SkillCatalogTest {

    private final SkillCatalog catalog = new SkillCatalog();

    @Test
    void everySkillKeyHasAValidFile() {
        assertThat(catalog.all()).extracting(Skill::key).containsExactly(SkillKey.values());
        assertThat(catalog.all()).allSatisfy(s -> {
            assertThat(s.command()).startsWith("/");
            assertThat(s.instructions()).doesNotStartWith("---").isNotBlank();
        });
    }

    @Test
    void onlyQuizIsBackendCode() {
        assertThat(catalog.all()).filteredOn(Skill::isTool).extracting(Skill::key).containsExactly(SkillKey.QUIZ);
        assertThat(catalog.get(SkillKey.SUMMARY).command()).isEqualTo("/resumen");
    }

    @Test
    void frontmatterBodyIsSeparatedFromTheHeader() {
        Frontmatter fm = Frontmatter.read("---\nname: X\nkind: text\n---\n\nBody line.\n");
        assertThat(fm.get("name")).isEqualTo("X");
        assertThat(fm.body()).isEqualTo("Body line.");
        assertThat(Frontmatter.read("No header").body()).isEqualTo("No header");
    }
}
