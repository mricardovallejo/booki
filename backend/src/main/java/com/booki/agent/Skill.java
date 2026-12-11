package com.booki.agent;

import com.booki.domain.SkillKey;

/**
 * One skill from {@code skills/<key>.md}. {@code kind} is {@code text}
 * (instructions the agent reads) or {@code tool} (backend code the agent calls;
 * its {@code instructions} say how to use it in the conversation).
 */
public record Skill(SkillKey key, String name, String command, String kind, String description, String instructions) {

    public boolean isTool() {
        return "tool".equals(kind);
    }
}
