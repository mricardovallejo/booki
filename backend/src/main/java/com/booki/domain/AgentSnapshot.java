package com.booki.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * The agent a session runs on, frozen when the session is created (ADR-035).
 * Editing or deleting the agent later never changes a running session — the
 * tutor doesn't switch personality mid-conversation and the prompt prefix stays
 * cacheable. Embedded in {@link Session} (the {@code sessions.agent_*} columns).
 *
 * <p>{@code agentId} is only a link back for the UI: null for BooKI, and set to
 * null by the database when the agent is deleted. {@code content} is null only
 * on sessions created before V2 that ran on BooKI — they read BooKI's current
 * text.
 */
@Embeddable
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AgentSnapshot {

    @Column(name = "agent_id")
    private Long agentId;

    @Column(name = "agent_name", length = 120, nullable = false)
    private String name;

    @Column(name = "agent_system", nullable = false)
    private Boolean system;

    @Column(name = "agent_content", columnDefinition = "TEXT")
    private String content;

    /** Sorted, comma-separated wire names, as in {@code agents.fixed_skills}. */
    @Column(name = "agent_fixed_skills", length = 400, nullable = false)
    private String fixedSkills;

    @Column(name = "agent_snapshot_at", nullable = false)
    private Instant snapshotAt;

    /**
     * The user skills this agent can use, frozen with it (ADR-036): JSON, see
     * {@link com.booki.agent.SnapshotSkills}. Null = core skills only.
     */
    @Column(name = "agent_skills", columnDefinition = "TEXT")
    private String skills;

    /** Without user skills — BooKI and agents that only use core skills. */
    public AgentSnapshot(Long agentId, String name, Boolean system, String content, String fixedSkills,
                         Instant snapshotAt) {
        this(agentId, name, system, content, fixedSkills, snapshotAt, null);
    }

    public boolean isSystem() {
        return Boolean.TRUE.equals(system);
    }
}
