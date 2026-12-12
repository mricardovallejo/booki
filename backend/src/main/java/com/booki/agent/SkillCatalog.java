package com.booki.agent;

import com.booki.domain.SkillKey;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The skills (ADR-035), one Markdown file per {@link SkillKey} under
 * {@code skills/}: frontmatter for the catalog (name, command, kind,
 * description), body for the instructions the agent reads. Read-only for users;
 * changed by editing the files and deploying. Loaded and validated at startup.
 */
@Component
public class SkillCatalog {

    private final Map<SkillKey, Skill> skills = new EnumMap<>(SkillKey.class);
    private final String quizGrading;

    public SkillCatalog() {
        for (SkillKey key : SkillKey.values()) {
            skills.put(key, load(key));
        }
        this.quizGrading = read("skills/quiz-grading.md");
    }

    /**
     * How the quiz skill grades an answer — the same text for the quiz panel and
     * the chat. Ends with the SCORE/FEEDBACK format the backend parses.
     */
    public String quizGrading() {
        return quizGrading;
    }

    /** Every skill, in enum order — stable, so prompt sections built from it are too. */
    public List<Skill> all() {
        return List.copyOf(skills.values());
    }

    public Skill get(SkillKey key) {
        return skills.get(key);
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing skill file " + path, e);
        }
    }

    private static Skill load(SkillKey key) {
        String path = "skills/" + key.wire() + ".md";
        String content = read(path);
        Frontmatter fm = Frontmatter.read(content);
        for (String required : List.of("name", "command", "kind", "description")) {
            if (fm.get(required) == null) {
                throw new IllegalStateException(path + ": frontmatter is missing '" + required + "'");
            }
        }
        if (!Arrays.asList("text", "tool").contains(fm.get("kind"))) {
            throw new IllegalStateException(path + ": kind must be 'text' or 'tool'");
        }
        if (fm.body().isBlank()) {
            throw new IllegalStateException(path + ": no instructions");
        }
        return new Skill(key, fm.get("name"), fm.get("command"), fm.get("kind"), fm.get("description"), fm.body());
    }
}
