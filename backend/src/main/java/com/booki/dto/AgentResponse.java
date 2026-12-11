package com.booki.dto;

import java.time.Instant;
import java.util.List;

/** One agent with its Markdown. {@code content} is always null for the system agent (BooKI). */
public record AgentResponse(
        Long id,
        String name,
        boolean system,
        boolean isDefault,
        List<String> fixedSkills,
        Instant updatedAt,
        String content) {
}
