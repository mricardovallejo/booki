package com.booki.dto;

import lombok.Data;

import java.time.Instant;
import java.util.List;

@Data
public class SessionResponse {
    private Long id;
    private Long documentId;
    private String title;
    private Integer startPage;
    private Integer endPage;
    private Integer currentPage;
    /** The snapshotted agent (BooKI's id is 0). */
    private Long agentId;
    private String agentName;

    /** Skills available in this session — drives the quick actions and slash commands. */
    private List<String> skills;

    private String language;

    /** The resolved provider actually in effect for this session (never null, even if the session didn't pick one explicitly). */
    private String aiProvider;

    private Instant createdAt;
}
