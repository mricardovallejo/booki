package com.booki.dto;

import com.booki.agent.Skill;

import java.util.Map;

/**
 * A skill as the client sees it — never its instructions. {@code core} skills
 * ship with BooKI; the others are the user's own ({@code id} set). The
 * quick-action maps are keyed by session language (en, es, fr).
 */
public record SkillResponse(String key, String name, String command, String kind, String description,
                            boolean core, Long id,
                            Map<String, String> quickActionLabel, Map<String, String> quickActionText) {

    public static SkillResponse of(Skill skill) {
        return of(skill, null);
    }

    public static SkillResponse of(Skill skill, Long id) {
        return new SkillResponse(skill.key().wire(), skill.name(), skill.command(), skill.kind(),
                skill.description(), skill.core(), id, skill.quickActionLabel(), skill.quickActionText());
    }
}
