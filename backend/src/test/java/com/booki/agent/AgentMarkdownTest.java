package com.booki.agent;

import com.booki.domain.SkillKey;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentMarkdownTest {

    @Test
    void readsNameAndSortedKnownSkills() {
        AgentMarkdown.Meta meta = AgentMarkdown.parse("""
                ---
                name: Exam coach
                fixed-skills: [ Quiz , explain, Bad Key! ]
                ---
                body""");
        assertThat(meta.name()).contains("Exam coach");
        assertThat(meta.fixedSkills()).containsExactly(SkillKey.EXPLAIN, SkillKey.QUIZ);
        assertThat(meta.fixedSkillsColumn()).isEqualTo("explain,quiz");
    }

    @Test
    void noFrontmatterMeansNoNameAndNoSkills() {
        AgentMarkdown.Meta meta = AgentMarkdown.parse("Just a persona, no header.");
        assertThat(meta.name()).isEmpty();
        assertThat(meta.fixedSkills()).isEmpty();
    }

    @Test
    void rejectsBlankAndOversizedContent() {
        assertThatThrownBy(() -> AgentMarkdown.validate("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentMarkdown.validate("x".repeat(AgentMarkdown.MAX_CHARS + 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shippedBookiAndTemplateParse() {
        SystemAgents agents = new SystemAgents();
        assertThat(agents.bookiFixedSkills()).containsExactly(SkillKey.DISCUSSION, SkillKey.EXPLAIN);
        assertThat(AgentMarkdown.parse(agents.template()).name()).contains("My agent");
        assertThat(agents.bookiContent().length()).isLessThanOrEqualTo(AgentMarkdown.MAX_CHARS);
    }
}
