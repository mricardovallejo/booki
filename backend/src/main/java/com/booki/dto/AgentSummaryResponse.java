package com.booki.dto;

import java.time.Instant;
import java.util.List;

/**
 * An agent in a list — no content. {@code system} is true only for BooKI;
 * exactly one agent in a list has {@code isDefault}.
 */
public record AgentSummaryResponse(
        Long id,
        String name,
        boolean system,
        boolean isDefault,
        List<String> fixedSkills,
        Instant updatedAt) {
}
