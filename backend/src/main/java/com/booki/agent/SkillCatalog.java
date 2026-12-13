package com.booki.agent;

import com.booki.domain.AgentSnapshot;
import com.booki.domain.SkillKey;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The core skills (ADR-035, ADR-036): every {@code skills/<key>.md} on the
 * classpath, discovered at startup — adding a core skill is adding a file.
 * Frontmatter for the catalog, body for the instructions. Read-only; changed by
 * editing the files and deploying. {@code quiz-grading.md} is not a skill: it is
 * the quiz tool's grading text.
 *
 * <p>Also resolves an agent's <em>toolbox</em>: the skills it declared, core
 * ones from here and the user's own from its session snapshot.
 */
@Component
public class SkillCatalog {

    /** Skills backend code depends on: startup fails without them. */
    private static final List<SkillKey> REQUIRED = List.of(SkillKey.QUIZ, SkillKey.SUMMARY);
    /** Display order of the original skills; any other core skill follows alphabetically. */
    private static final List<SkillKey> ORDER = List.of(
            SkillKey.EXPLAIN, SkillKey.SUMMARY, SkillKey.MNEMONIC, SkillKey.QUIZ, SkillKey.DISCUSSION);
    private static final String GRADING_FILE = "quiz-grading.md";

    private final Map<SkillKey, Skill> core;
    private final String quizGrading;

    public SkillCatalog() {
        this.core = loadCore();
        this.quizGrading = read(new ClassPathResource("skills/" + GRADING_FILE));
    }

    /**
     * How the quiz skill grades an answer — the same text for the quiz panel and
     * the chat. Ends with the SCORE/FEEDBACK format the backend parses.
     */
    public String quizGrading() {
        return quizGrading;
    }

    /** Every core skill, in a stable order — prompt sections built from it are stable too. */
    public List<Skill> all() {
        return List.copyOf(core.values());
    }

    /** A core skill; throws for an unknown key (only used with the code-bound constants). */
    public Skill get(SkillKey key) {
        Skill skill = core.get(key);
        if (skill == null) {
            throw new IllegalArgumentException("Unknown core skill: " + key);
        }
        return skill;
    }

    public Optional<Skill> find(SkillKey key) {
        return Optional.ofNullable(core.get(key));
    }

    public boolean isCore(SkillKey key) {
        return core.containsKey(key);
    }

    /**
     * The skills an agent can use, in a stable order: the keys of its
     * {@code skills:} line (all core skills when it has none), plus its fixed
     * skills. Core keys resolve here, others from the snapshot's user skills;
     * a key that resolves to nothing is dropped.
     */
    public List<Skill> toolbox(AgentSnapshot agent) {
        AgentMarkdown.Meta meta = AgentMarkdown.parse(agent.getContent());
        Map<SkillKey, Skill> userSkills = SnapshotSkills.read(agent.getSkills());

        Set<SkillKey> keys = new LinkedHashSet<>(meta.skills().orElseGet(() -> List.copyOf(core.keySet())));
        keys.addAll(AgentMarkdown.skillsFromColumn(agent.getFixedSkills()));

        List<Skill> result = new ArrayList<>();
        for (SkillKey key : keys) {
            Skill skill = core.containsKey(key) ? core.get(key) : userSkills.get(key);
            if (skill != null) {
                result.add(skill);
            }
        }
        return result;
    }

    /** The user skill keys an agent's Markdown asks for — what a new session must snapshot. */
    public List<SkillKey> userSkillKeys(String agentContent) {
        AgentMarkdown.Meta meta = AgentMarkdown.parse(agentContent);
        Set<SkillKey> keys = new LinkedHashSet<>(meta.skills().orElse(List.of()));
        keys.addAll(meta.fixedSkills());
        return keys.stream().filter(k -> !core.containsKey(k)).toList();
    }

    // ------------------------------------------------------------------

    private static Map<SkillKey, Skill> loadCore() {
        Resource[] files;
        try {
            files = new PathMatchingResourcePatternResolver().getResources("classpath*:skills/*.md");
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list skills/*.md", e);
        }
        List<Skill> skills = new ArrayList<>();
        for (Resource file : files) {
            String filename = file.getFilename();
            if (filename == null || filename.equals(GRADING_FILE)) {
                continue;
            }
            String stem = filename.substring(0, filename.length() - ".md".length());
            if (!SkillKey.isValid(stem)) {
                throw new IllegalStateException("skills/" + filename + ": file name is not a valid skill key");
            }
            skills.add(SkillMarkdown.parseCore(new SkillKey(stem), read(file), "skills/" + filename));
        }
        skills.sort(Comparator.comparingInt((Skill s) -> {
            int i = ORDER.indexOf(s.key());
            return i < 0 ? ORDER.size() : i;
        }).thenComparing(Skill::key));

        Map<SkillKey, Skill> byKey = new LinkedHashMap<>();
        skills.forEach(s -> byKey.put(s.key(), s));
        for (SkillKey required : REQUIRED) {
            if (!byKey.containsKey(required)) {
                throw new IllegalStateException("Missing core skill file skills/" + required.wire() + ".md");
            }
        }
        return byKey;
    }

    private static String read(Resource resource) {
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing skill file " + resource.getDescription(), e);
        }
    }
}
