package com.booki.agent;

import com.booki.domain.AgentSnapshot;
import com.booki.domain.SkillKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkillCatalogTest {

    private final SkillCatalog catalog = new SkillCatalog();

    @Test
    void coreSkillsAreDiscoveredFromTheFolder() {
        assertThat(catalog.all()).extracting(Skill::key).containsExactly(
                SkillKey.EXPLAIN, SkillKey.SUMMARY, SkillKey.MNEMONIC, SkillKey.QUIZ, SkillKey.DISCUSSION);
        assertThat(catalog.all()).allSatisfy(s -> {
            assertThat(s.core()).isTrue();
            assertThat(s.command()).startsWith("/");
            assertThat(s.instructions()).doesNotStartWith("---").isNotBlank();
            assertThat(s.quickActionLabel()).containsKeys("en", "es", "fr");
            assertThat(s.quickActionText()).containsKeys("en", "es", "fr");
        });
    }

    @Test
    void onlyQuizIsBackendCode() {
        assertThat(catalog.all()).filteredOn(Skill::isTool).extracting(Skill::key).containsExactly(SkillKey.QUIZ);
        assertThat(catalog.get(SkillKey.SUMMARY).command()).isEqualTo("/resumen");
        assertThat(catalog.get(SkillKey.DISCUSSION).quickActionLabel()).containsEntry("es", "Discutamos");
    }

    @Test
    void frontmatterBodyIsSeparatedFromTheHeader() {
        Frontmatter fm = Frontmatter.read("---\nname: X\nkind: text\n---\n\nBody line.\n");
        assertThat(fm.get("name")).isEqualTo("X");
        assertThat(fm.body()).isEqualTo("Body line.");
        assertThat(Frontmatter.read("No header").body()).isEqualTo("No header");
    }

    @Test
    void anAgentWithoutASkillsLineGetsEveryCoreSkill() {
        AgentSnapshot agent = snapshot("---\nname: A\nfixed-skills: [quiz]\n---\nBody", "quiz", null);
        assertThat(catalog.toolbox(agent)).extracting(Skill::key)
                .containsExactly(SkillKey.EXPLAIN, SkillKey.SUMMARY, SkillKey.MNEMONIC, SkillKey.QUIZ, SkillKey.DISCUSSION);
    }

    @Test
    void theToolboxIsTheSkillsLinePlusFixedSkillsWithUserSkillsFromTheSnapshot() {
        Skill vocabulary = SkillMarkdown.parseUser(new SkillKey("vocabulary"),
                "---\nname: Vocabulary\ndescription: Key words.\n---\nPick key words.");
        AgentSnapshot agent = snapshot(
                "---\nname: A\nfixed-skills: [explain]\nskills: [vocabulary, quiz, gone]\n---\nBody",
                "explain", SnapshotSkills.write(List.of(vocabulary)));

        List<Skill> toolbox = catalog.toolbox(agent);
        assertThat(toolbox).extracting(s -> s.key().wire()).containsExactly("vocabulary", "quiz", "explain");
        assertThat(toolbox.get(0).core()).isFalse();
        assertThat(toolbox.get(0).kind()).isEqualTo("text");
        assertThat(toolbox.get(0).instructions()).isEqualTo("Pick key words.");
    }

    @Test
    void userSkillKeysAreTheNonCoreOnes() {
        assertThat(catalog.userSkillKeys("---\nfixed-skills: [mine]\nskills: [explain, vocabulary]\n---\nx"))
                .extracting(SkillKey::wire).containsExactly("vocabulary", "mine");
    }

    @Test
    void userSkillsAreAlwaysText() {
        Skill s = SkillMarkdown.parseUser(new SkillKey("sneaky"), "---\nkind: tool\n---\nDo things.");
        assertThat(s.kind()).isEqualTo("text");
        assertThat(s.name()).isEqualTo("sneaky");
        assertThat(s.command()).isEqualTo("/sneaky");
        assertThatThrownBy(() -> SkillMarkdown.parseUser(new SkillKey("empty"), "---\nname: X\n---\n"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SkillMarkdown.parseUser(new SkillKey("bad"), "---\ncommand: no slash\n---\nx"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void localizedValuesAreParsed() {
        assertThat(SkillMarkdown.localized("{en: \"Say \\\"hi\\\"\", es: \"Hola, qué tal\"}"))
                .isEqualTo(Map.of("en", "Say \"hi\"", "es", "Hola, qué tal"));
        assertThat(SkillMarkdown.localized(null)).isEmpty();
    }

    @Test
    void anUnreadableSnapshotMeansNoUserSkills() {
        assertThat(SnapshotSkills.read("not json")).isEmpty();
        assertThat(SnapshotSkills.write(List.of())).isNull();
    }

    @Test
    void skillKeysAreLenientOnReadAndStrictOnBuild() {
        assertThat(SkillKey.fromWire(" Case-Analysis ")).contains(new SkillKey("case_analysis"));
        assertThat(SkillKey.fromWire("SUMMARY")).contains(SkillKey.SUMMARY);
        assertThat(SkillKey.fromWire("9lives")).isEmpty();
        assertThatThrownBy(() -> new SkillKey("Nope!")).isInstanceOf(IllegalArgumentException.class);
    }

    private static AgentSnapshot snapshot(String content, String fixed, String skills) {
        return new AgentSnapshot(1L, "A", false, content, fixed, Instant.EPOCH, skills);
    }
}
