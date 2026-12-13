package com.booki.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * A user's own skill (ADR-036): one Markdown text, always a {@code text} skill —
 * instructions, never code. Core skills are not rows; they live on the
 * classpath (see {@link com.booki.agent.SkillCatalog}).
 */
@Entity
@Table(name = "skills")
@Getter
@Setter
@NoArgsConstructor
public class UserSkill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Wire key, unique per user, never a core skill's. Fixed at creation: agents refer to it. */
    @Column(name = "skill_key", nullable = false, length = SkillKey.MAX_LENGTH)
    private String key;

    @Column(nullable = false, length = 120)
    private String name;

    /** The Markdown, frontmatter included. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @CreationTimestamp
    @Column(nullable = false, updatable = false, name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false, name = "updated_at")
    private Instant updatedAt;

    public SkillKey skillKey() {
        return new SkillKey(key);
    }
}
