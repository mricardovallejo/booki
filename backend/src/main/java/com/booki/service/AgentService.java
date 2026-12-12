package com.booki.service;

import com.booki.domain.AgentSnapshot;
import com.booki.domain.Session;
import com.booki.dto.AgentRequest;
import com.booki.dto.AgentResponse;
import com.booki.dto.AgentSummaryResponse;
import com.booki.dto.AgentTemplateResponse;

import java.util.List;

/**
 * Agents (ADR-035): BooKI, the system agent, plus each user's own. Only the
 * caller's own agents can be edited, duplicated or deleted — BooKI never.
 */
public interface AgentService {

    /** BooKI first, then the user's agents. */
    List<AgentSummaryResponse> list(Long userId);

    AgentResponse get(Long userId, Long agentId);

    AgentTemplateResponse template();

    AgentResponse create(Long userId, AgentRequest request);

    AgentResponse duplicate(Long userId, Long agentId);

    AgentResponse update(Long userId, Long agentId, AgentRequest request);

    void delete(Long userId, Long agentId);

    /** Returns the refreshed list. */
    List<AgentSummaryResponse> setDefault(Long userId, Long agentId);

    /**
     * Freezes the agent a new session runs on: the requested one (BooKI = 0, or
     * one of the user's own — 404 otherwise), else the user's default, else BooKI.
     */
    AgentSnapshot snapshotForNewSession(Long userId, Long requestedAgentId);

    /**
     * The snapshot to run a session on, completing legacy rows: no snapshot at
     * all (created before V2) or BooKI without content both mean "BooKI as it is
     * now".
     */
    AgentSnapshot effectiveSnapshot(Session session);
}
