package com.booki.dto;

/** The starting Markdown for a new user skill, plus the size limit. */
public record SkillTemplateResponse(String content, int maxChars) {
}
