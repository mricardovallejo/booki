package com.booki.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class QuizConfigResponse {
    /** The agent that wrote the questions (and will grade the answers). */
    private String agentName;
    private Integer questionCount;
    private Integer startPage;
    private Integer endPage;
    /** Links this quiz round's answers and report to what was actually requested. See ADR-030. */
    private Long quizRequestId;
}
