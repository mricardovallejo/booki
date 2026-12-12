package com.booki.agent;

import com.booki.domain.SkillKey;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.ArrayList;
import java.util.List;

/**
 * The tools the agent can call during a turn (ADR-035). Spring AI reads the
 * {@link Tool} annotations, sends the model a JSON schema for each method, and
 * runs the method when the model asks for it — the model decides <em>when</em>,
 * this code decides <em>what happens</em>.
 *
 * <p>One instance per turn (it remembers which skills were loaded, so the turn
 * can be recorded with its skill); cheap to create.
 */
public class SkillTools {

    private final SkillCatalog catalog;
    private final List<SkillKey> loaded = new ArrayList<>();

    public SkillTools(SkillCatalog catalog) {
        this.catalog = catalog;
    }

    @Tool(name = "loadSkill", description = """
            Loads the instructions of one of your skills. Call it before using a skill that is \
            listed under "Other skills", then follow the instructions it returns.""")
    public String loadSkill(@ToolParam(description = "The skill key, for example: summary") String skill) {
        return SkillKey.fromWire(skill)
                .map(key -> {
                    loaded.add(key);
                    return catalog.get(key).instructions();
                })
                .orElse("Unknown skill \"" + skill + "\". Valid keys: "
                        + String.join(", ", catalog.all().stream().map(s -> s.key().wire()).toList()) + ".");
    }

    /** The first skill the agent loaded this turn, if any. */
    public SkillKey firstLoaded() {
        return loaded.isEmpty() ? null : loaded.get(0);
    }
}
