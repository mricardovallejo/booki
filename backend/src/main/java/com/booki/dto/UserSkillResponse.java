package com.booki.dto;

import java.time.Instant;

/** One of the user's own skills, with its Markdown (ADR-036). */
public record UserSkillResponse(Long id, String key, String name, String command, String description,
                                Instant updatedAt, String content) {
}
