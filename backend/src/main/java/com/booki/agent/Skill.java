package com.booki.agent;

import com.booki.domain.SkillKey;

import java.util.Map;

/**
 * One skill (ADR-035, ADR-036): a core skill from {@code skills/<key>.md} or a
 * user's own from the {@code skills} table. {@code kind} is {@code text}
 * (instructions the agent reads) or {@code tool} (backend code the agent
 * calls; its {@code instructions} say how to use it in the conversation) —
 * user skills are always {@code text}.
 *
 * <p>{@code quickActionLabel} / {@code quickActionText} are keyed by session
 * language (en, es, fr): the button the chat shows and the message it sends.
 * Empty when the skill has no quick action.
 */
public record Skill(SkillKey key, String name, String command, String kind, String description,
                    String instructions, boolean core,
                    Map<String, String> quickActionLabel, Map<String, String> quickActionText) {

    public Skill {
        quickActionLabel = quickActionLabel == null ? Map.of() : Map.copyOf(quickActionLabel);
        quickActionText = quickActionText == null ? Map.of() : Map.copyOf(quickActionText);
    }

    public boolean isTool() {
        return "tool".equals(kind);
    }
}
