package com.booki.dto;

import com.booki.agent.SkillMarkdown;
import com.booki.domain.SkillKey;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Create or update a user skill. On create, no content means "start from the
 * template" and no key means "derive it from the name". The key can't change
 * after creation — agents refer to it; on update it is ignored.
 */
@Data
public class UserSkillRequest {

    @Size(max = SkillKey.MAX_LENGTH)
    private String key;

    @Size(max = SkillMarkdown.MAX_CHARS)
    private String content;
}
