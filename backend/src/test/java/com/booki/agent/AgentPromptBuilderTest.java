package com.booki.agent;

import com.booki.ai.ActivityContent;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.Document;
import com.booki.domain.Session;
import com.booki.domain.SkillKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AgentPromptBuilderTest {

    private final AgentPromptBuilder builder = new AgentPromptBuilder(new SystemAgents(), new SkillCatalog());

    private static Session session(String language) {
        Document document = new Document();
        document.setTitle("Bees.pdf");
        Session session = new Session();
        session.setDocument(document);
        session.setLanguage(language);
        return session;
    }

    private static AgentSnapshot coach() {
        return new AgentSnapshot(7L, "Coach", false,
                "---\nname: Coach\nfixed-skills: [quiz]\n---\nDirect and {curly} encouraging.", "quiz", Instant.EPOCH);
    }

    @Test
    void systemPromptIsOrderedStableFirstVariableLast() {
        String system = builder.system(session("es"), coach(), new ActivityContent.PlainText("Page text {x}"));

        int rules = system.indexOf("You are BooKI");
        int agent = system.indexOf("# Your agent: Coach");
        int fixed = system.indexOf("# Skills you always have");
        int others = system.indexOf("# Other skills");
        int sessionFacts = system.indexOf("# This session");
        int pages = system.indexOf("<<<BEGIN DOCUMENT>>>");
        assertThat(rules).isZero().isLessThan(agent);
        assertThat(agent).isLessThan(fixed);
        assertThat(fixed).isLessThan(others);
        assertThat(others).isLessThan(sessionFacts);
        assertThat(sessionFacts).isLessThan(pages);

        assertThat(system).contains("Direct and {curly} encouraging.").doesNotContain("fixed-skills:");
        assertThat(system).contains("## Quiz (quiz)");                       // fixed: full instructions
        assertThat(system).contains("- summary: Summarizes the active page range");  // on demand: index only
        assertThat(system).doesNotContain("Condense the supplied pages");  // ...not its instructions
        assertThat(system).contains("Session language: Spanish.", "Page text {x}");
    }

    @Test
    void samePromptOnEveryTurnOfASession() {
        Session session = session("en");
        ActivityContent pages = new ActivityContent.PlainText("Same pages");
        assertThat(builder.system(session, coach(), pages)).isEqualTo(builder.system(session, coach(), pages));
    }

    @Test
    void pdfProvidersGetANoteInsteadOfTheText() {
        String system = builder.system(session("en"), coach(), new ActivityContent.DocumentReference(new byte[0], 3, 5));
        assertThat(system).contains("active pages are 3-5", "attached to the reader's message as a PDF")
                .doesNotContain("BEGIN DOCUMENT");
    }

    @Test
    void userTurnCarriesTheRequestedSkillAndEndsWithTheLanguage() {
        String user = builder.user(session("fr"), SkillKey.SUMMARY, "/resumen");
        assertThat(user).startsWith("/resumen").contains("Use your Summary skill", "Condense the supplied pages")
                .endsWith("(Reply in French.)");
        assertThat(builder.user(session("en"), null, "hi")).isEqualTo("hi\n\n(Reply in English.)");
    }

    @Test
    void loadSkillReturnsInstructionsAndRemembersTheSkill() {
        SkillTools tools = new SkillTools(new SkillCatalog());
        assertThat(tools.loadSkill("mnemonic")).contains("memory aid");
        assertThat(tools.loadSkill("nope")).startsWith("Unknown skill");
        assertThat(tools.firstLoaded()).isEqualTo(SkillKey.MNEMONIC);
    }
}
