package com.booki.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false, name = "password_hash")
    private String passwordHash;

    @Column(nullable = false)
    private String name;

    @CreationTimestamp
    @Column(nullable = false, updatable = false, name = "created_at")
    private Instant createdAt;

    /**
     * The owned reader profile new sessions default to. Registration provisions
     * one; null remains valid after deletion, in which case sessions fall back
     * to the shipped "General reader" template.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "default_reader_profile_id")
    private ReaderProfile defaultReaderProfile;

    /**
     * The agent new sessions start with (ADR-035). Null = BooKI, the system
     * agent; deleting this agent sets it back to null (FK ON DELETE SET NULL).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "default_agent_id")
    private Agent defaultAgent;

    /** Which conversational capabilities (quiz/summary/explain/mnemonic) this account allows — account-wide, not per tutor profile. */
    @Convert(converter = CapabilitySetConverter.class)
    @Column(nullable = false, length = 120, name = "enabled_capabilities")
    private Set<Capability> enabledCapabilities = EnumSet.allOf(Capability.class);

    /** Default recipient for sent reports. Null falls back to the app's global default (see ReportRecipientResolver, ADR-030). */
    @Column(name = "default_report_email")
    private String defaultReportEmail;
}
