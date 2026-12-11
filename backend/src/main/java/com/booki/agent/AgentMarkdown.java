package com.booki.agent;

import com.booki.domain.SkillKey;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the frontmatter of an agent's Markdown:
 *
 * <pre>
 * ---
 * name: My teacher
 * fixed-skills: [explain, quiz]
 * ---
 * </pre>
 *
 * Lenient on purpose — users write this by hand: a missing frontmatter just
 * means no name and no fixed skills, and unknown skill names are dropped.
 */
public final class AgentMarkdown {

    /** Cap on an agent's text, so an agent can't bloat the prompt back to where the slots were. */
    public static final int MAX_CHARS = 4000;

    private static final Pattern FRONTMATTER = Pattern.compile("\\A\\s*---\\s*\\R(.*?)\\R---", Pattern.DOTALL);

    private AgentMarkdown() {
    }

    public record Frontmatter(Optional<String> name, List<SkillKey> fixedSkills) {

        /** Sorted, comma-separated wire names — the {@code agents.fixed_skills} column. */
        public String fixedSkillsColumn() {
            return String.join(",", fixedSkills.stream().map(SkillKey::wire).toList());
        }
    }

    public static Frontmatter parse(String content) {
        Matcher m = FRONTMATTER.matcher(content == null ? "" : content);
        if (!m.find()) {
            return new Frontmatter(Optional.empty(), List.of());
        }
        String name = null;
        List<SkillKey> skills = List.of();
        for (String line : m.group(1).split("\\R")) {
            int colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String key = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (key.equals("name") && !value.isEmpty()) {
                name = value;
            } else if (key.equals("fixed-skills")) {
                skills = parseSkills(value);
            }
        }
        return new Frontmatter(Optional.ofNullable(name), skills);
    }

    /** {@code "[quiz, explain, nope]"} → [EXPLAIN, QUIZ]: deduplicated, enum (= stable) order. */
    static List<SkillKey> parseSkills(String value) {
        String inner = value.replaceAll("^\\[|]$", "");
        return Arrays.stream(inner.split(","))
                .map(SkillKey::fromWire)
                .flatMap(Optional::stream)
                .distinct()
                .sorted()
                .toList();
    }

    /** The column form back to keys — tolerant of blanks. */
    public static List<SkillKey> skillsFromColumn(String column) {
        return parseSkills(column == null ? "" : column);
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
