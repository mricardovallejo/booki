package com.booki.dto;

import com.booki.agent.AgentMarkdown;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Create or update an agent. Both fields optional: on create, no content means
 * "start from the template" and no name means "use the frontmatter's"; on
 * update, a missing field is left unchanged.
 */
@Data
public class AgentRequest {

    @Size(max = 120)
    private String name;

    @Size(max = AgentMarkdown.MAX_CHARS)
    private String content;
}
