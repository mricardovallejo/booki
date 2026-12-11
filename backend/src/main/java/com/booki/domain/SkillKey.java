package com.booki.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * The skills an agent can use (ADR-035). The wire value is the lowercase name,
 * as in an agent's {@code fixed-skills: [explain, quiz]} frontmatter and the
 * API's {@code skill} field.
 */
public enum SkillKey {
    EXPLAIN,
    SUMMARY,
    MNEMONIC,
    QUIZ;

    public String wire() {
        return name().toLowerCase();
    }

    /** Lenient lookup for user-written frontmatter: unknown names are simply empty. */
    public static Optional<SkillKey> fromWire(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(k -> k.name().equals(normalized)).findFirst();
    }
}
