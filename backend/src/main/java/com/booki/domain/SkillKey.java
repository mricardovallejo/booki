package com.booki.domain;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A skill's key (ADR-035, ADR-036): lowercase letters, digits and underscores,
 * as in an agent's {@code skills: [explain, quiz]} frontmatter and the API's
 * {@code skill} field. Skills are data, not an enum: core skills are files
 * under {@code skills/}, user skills rows in {@code skills}. Whether a key
 * names an existing skill is the catalog's call, not this type's.
 *
 * <p>The constants are the core skills that backend code refers to directly.
 */
public record SkillKey(String value) implements Comparable<SkillKey> {

    public static final int MAX_LENGTH = 40;
    private static final Pattern VALID = Pattern.compile("[a-z][a-z0-9_]{0,39}");

    public static final SkillKey EXPLAIN = new SkillKey("explain");
    public static final SkillKey SUMMARY = new SkillKey("summary");
    public static final SkillKey MNEMONIC = new SkillKey("mnemonic");
    public static final SkillKey QUIZ = new SkillKey("quiz");
    public static final SkillKey DISCUSSION = new SkillKey("discussion");

    public SkillKey {
        if (value == null || !VALID.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid skill key: " + value);
        }
    }

    public String wire() {
        return value;
    }

    public static boolean isValid(String value) {
        return value != null && VALID.matcher(value).matches();
    }

    /** Lenient lookup for user-written text: trims, lowercases, maps '-' to '_'; malformed keys are empty. */
    public static Optional<SkillKey> fromWire(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toLowerCase().replace('-', '_');
        return isValid(normalized) ? Optional.of(new SkillKey(normalized)) : Optional.empty();
    }

    @Override
    public int compareTo(SkillKey other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
