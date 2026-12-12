package com.booki.agent;

import com.booki.domain.SkillKey;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The agents that live in code, not in the database (ADR-035):
 *
 * <ul>
 *   <li><b>BooKI</b>, the system agent — {@code agents/booki.md}. Default for
 *   every account, private (never sent to the client), changed by editing the
 *   file and deploying. Its API id is {@link #BOOKI_ID}: real agents start at 1,
 *   so 0 never collides.</li>
 *   <li>The guided <b>template</b> new agents start from — {@code agents/template.md}.</li>
 *   <li>The <b>base rules</b> every agent runs under — {@code agents/base-rules.md}.</li>
 * </ul>
 *
 * Loaded once at startup: a missing file fails fast instead of at the first chat.
 */
@Component
public class SystemAgents {

    public static final long BOOKI_ID = 0L;
    public static final String BOOKI_NAME = "BooKI";

    private final String bookiContent;
    private final List<SkillKey> bookiFixedSkills;
    private final String template;
    private final String baseRules;

    public SystemAgents() {
        this.baseRules = read("agents/base-rules.md");
        this.bookiContent = read("agents/booki.md");
        this.bookiFixedSkills = AgentMarkdown.parse(bookiContent).fixedSkills();
        this.template = read("agents/template.md");
    }

    public String bookiContent() {
        return bookiContent;
    }

    public List<SkillKey> bookiFixedSkills() {
        return bookiFixedSkills;
    }

    public String template() {
        return template;
    }

    /** The fixed rules every agent runs under, before the agent's own text — never editable. */
    public String baseRules() {
        return baseRules;
    }

    public static boolean isBooki(Long agentId) {
        return agentId == null || agentId == BOOKI_ID;
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing classpath resource " + path, e);
        }
    }
}
