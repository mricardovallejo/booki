package com.booki.service;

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
}
