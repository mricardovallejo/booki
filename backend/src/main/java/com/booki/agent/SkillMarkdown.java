package com.booki.agent;

import com.booki.domain.SkillKey;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a skill's Markdown — the same format for core files and user skills:
 *
 * <pre>
 * ---
 * name: Discussion
 * command: /discutir
 * kind: text
 * description: Opens a real discussion about the pages.
 * quick-action-label: {en: "Let's discuss", es: "Discutamos"}
 * quick-action-text: {en: "Let's discuss what I read.", es: "Discutamos lo que leí."}
 * ---
 * instructions…
 * </pre>
 */
public final class SkillMarkdown {

    /** Same cap as an agent: a skill must not bloat the prompt either. */
    public static final int MAX_CHARS = 4000;

    private static final Pattern LOCALIZED = Pattern.compile("([a-z]{2})\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern COMMAND = Pattern.compile("/[\\p{L}0-9_-]{1,30}");

    private SkillMarkdown() {
    }

    /** A core file: every field required, {@code kind} is {@code text} or {@code tool}. */
    static Skill parseCore(SkillKey key, String content, String source) {
        Frontmatter fm = Frontmatter.read(content);
        for (String required : List.of("name", "command", "kind", "description")) {
            if (fm.get(required) == null) {
                throw new IllegalStateException(source + ": frontmatter is missing '" + required + "'");
            }
        }
        if (!List.of("text", "tool").contains(fm.get("kind"))) {
            throw new IllegalStateException(source + ": kind must be 'text' or 'tool'");
        }
        if (fm.body().isBlank()) {
            throw new IllegalStateException(source + ": no instructions");
        }
        return build(key, fm, fm.get("kind"), true);
    }

    /**
     * A user skill: always {@code text}, whatever its frontmatter says. Throws
     * {@link IllegalArgumentException} (→ 400) when it can't be saved.
     */
    public static Skill parseUser(SkillKey key, String content) {
        validate(content);
        Frontmatter fm = Frontmatter.read(content);
        String command = fm.get("command");
        if (command != null && !COMMAND.matcher(command).matches()) {
            throw new IllegalArgumentException("command: must look like /word");
        }
        return build(key, fm, "text", false);
    }

    public static void validate(String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content: must not be blank");
        }
        if (content.length() > MAX_CHARS) {
            throw new IllegalArgumentException("content: at most " + MAX_CHARS + " characters");
        }
        if (Frontmatter.read(content).body().isBlank()) {
            throw new IllegalArgumentException("content: the instructions below the frontmatter are empty");
        }
    }

    private static Skill build(SkillKey key, Frontmatter fm, String kind, boolean core) {
        String name = fm.get("name") != null ? fm.get("name") : key.wire();
        String command = fm.get("command") != null ? fm.get("command") : "/" + key.wire();
        String description = fm.get("description") != null ? fm.get("description") : "";
        return new Skill(key, name, command, kind, description, fm.body(), core,
                localized(fm.get("quick-action-label")), localized(fm.get("quick-action-text")));
    }

    /** {@code {en: "Discuss", es: "Discutamos"}} → {en=Discuss, es=Discutamos}. */
    static Map<String, String> localized(String value) {
        Map<String, String> result = new LinkedHashMap<>();
        if (value == null) {
            return result;
        }
        Matcher m = LOCALIZED.matcher(value);
        while (m.find()) {
            result.put(m.group(1), m.group(2).replace("\\\"", "\"").replace("\\\\", "\\"));
        }
        return result;
    }
}
