package com.booki.dto;

/** The Markdown a new agent starts from, and the size cap. */
public record AgentTemplateResponse(String content, int maxChars) {
}
