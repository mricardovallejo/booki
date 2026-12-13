package com.booki.agent;

import com.booki.domain.SkillKey;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Reads the frontmatter of an agent's Markdown:
 *
 * <pre>
 * ---
 * name: My agent
 * description: One line about what this agent is for.
 * fixed-skills: [explain]
 * skills: [explain, summary, quiz, my_skill]
 * ---
 * </pre>
 *
 * {@code skills} is the agent's toolbox (ADR-036): core skills and the owner's
 * own; without it the agent gets every core skill. {@code fixed-skills} ride
 * in the prompt every turn and are part of the toolbox either way.
 *
 * <p>Lenient on purpose — users write this by hand: a missing frontmatter just
 * means no name and no fixed skills, and malformed skill names are dropped.
 */
public final class AgentMarkdown {

    /** Cap on an agent's text, so an agent can't bloat the prompt back to where the slots were. */
    public static final int MAX_CHARS = 4000;

    private AgentMarkdown() {
    }

    public record Meta(Optional<String> name, Optional<String> description, List<SkillKey> fixedSkills,
                       Optional<List<SkillKey>> skills) {

        /** Sorted, comma-separated wire names — the {@code agents.fixed_skills} column. */
        public String fixedSkillsColumn() {
            return String.join(",", fixedSkills.stream().map(SkillKey::wire).toList());
        }
    }

    public static Meta parse(String content) {
        Frontmatter fm = Frontmatter.read(content);
        String fixed = fm.get("fixed-skills");
        String skills = fm.get("skills");
        return new Meta(Optional.ofNullable(fm.get("name")), Optional.ofNullable(fm.get("description")),
                fixed == null ? List.of() : parseSkills(fixed).stream().sorted().toList(),
                skills == null ? Optional.empty() : Optional.of(parseSkills(skills)));
    }

    /** {@code "[quiz, explain, Nope!]"} → [quiz, explain]: deduplicated, in the order written. */
    static List<SkillKey> parseSkills(String value) {
        String inner = value.replaceAll("^\\[|]$", "");
        return Arrays.stream(inner.split(","))
                .map(SkillKey::fromWire)
                .flatMap(Optional::stream)
                .distinct()
                .toList();
    }

    /** The column form back to keys — tolerant of blanks. */
    public static List<SkillKey> skillsFromColumn(String column) {
        return parseSkills(column == null ? "" : column).stream().sorted().toList();
    }

    /** Throws {@link IllegalArgumentException} (→ 400) when the text can't be saved. */
    public static void validate(String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content: must not be blank");
        }
        if (content.length() > MAX_CHARS) {
            throw new IllegalArgumentException("content: at most " + MAX_CHARS + " characters");
        }
    }
}
