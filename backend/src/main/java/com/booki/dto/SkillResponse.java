package com.booki.dto;

import com.booki.agent.Skill;

/** A skill as the client sees it — never its instructions. */
public record SkillResponse(String key, String name, String command, String kind, String description) {

    public static SkillResponse of(Skill skill) {
        return new SkillResponse(skill.key().wire(), skill.name(), skill.command(), skill.kind(), skill.description());
    }
}
