package com.booki.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * A teacher written as one Markdown text (ADR-035): personality, how it
 * explains, who reads, difficulty. Always owned by a user — BooKI, the system
 * agent, is not a row; it lives on the classpath (see
 * {@link com.booki.agent.SystemAgents}).
 */
@Entity
@Table(name = "agents")
@Getter
@Setter
@NoArgsConstructor
public class Agent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 120)
    private String name;

    /** The Markdown, frontmatter included. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    /**
     * Parsed from the frontmatter on every write: comma-separated, sorted wire
     * names ({@code "explain,quiz"}). Denormalized so listing agents never
     * parses Markdown.
     */
    @Column(nullable = false, length = 120, name = "fixed_skills")
    private String fixedSkills = "";

    @CreationTimestamp
    @Column(nullable = false, updatable = false, name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false, name = "updated_at")
    private Instant updatedAt;
}
