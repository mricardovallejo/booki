package com.booki.dto;

import lombok.Data;

/** The agent new sessions start with. Null or BooKI's id (0) resets to BooKI. */
@Data
public class SetDefaultAgentRequest {

    private Long agentId;
}
