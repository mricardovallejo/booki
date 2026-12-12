package com.booki.dto;

import java.time.Instant;
import java.util.List;

/**
 * What the agent works with in a session (ADR-035) — served by
 * {@code GET /sessions/{id}/context} behind the ℹ button: the agent snapshot and
 * its skills, split into always-loaded and loaded-on-demand.
 */
public record SessionContextResponse(
        Long agentId,
        String agentName,
        boolean agentSystem,
        Instant agentSnapshotAt,
        String language,
        String documentTitle,
        List<SkillResponse> fixedSkills,
        List<SkillResponse> onDemandSkills) {
}
