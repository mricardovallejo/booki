package com.booki.agent;

import com.booki.domain.SkillKey;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The user skills frozen with a session's agent ({@code sessions.agent_skills},
 * ADR-036): a JSON array, so editing or deleting a skill never changes a running
 * session or its cached prompt prefix.
 */
public final class SnapshotSkills {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SnapshotSkills() {
    }

    record Entry(String key, String name, String command, String description, String instructions,
                 Map<String, String> quickActionLabel, Map<String, String> quickActionText) {
    }

    /** Null when there is nothing to freeze, so core-only sessions keep a NULL column. */
    public static String write(Collection<Skill> skills) {
        if (skills == null || skills.isEmpty()) {
            return null;
        }
        List<Entry> entries = skills.stream()
                .map(s -> new Entry(s.key().wire(), s.name(), s.command(), s.description(), s.instructions(),
                        s.quickActionLabel(), s.quickActionText()))
                .toList();
        return JSON.writeValueAsString(entries);
    }

    /** Lenient: a missing or unreadable snapshot means no user skills. */
    public static Map<SkillKey, Skill> read(String json) {
        Map<SkillKey, Skill> result = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            return result;
        }
        List<Entry> entries;
        try {
            entries = JSON.readValue(json, new TypeReference<List<Entry>>() { });
        } catch (JacksonException e) {
            return result;
        }
        for (Entry e : entries) {
            SkillKey.fromWire(e.key()).ifPresent(key -> result.put(key, new Skill(key, e.name(), e.command(),
                    "text", e.description() == null ? "" : e.description(), e.instructions(), false,
                    e.quickActionLabel(), e.quickActionText())));
        }
        return result;
    }
}
