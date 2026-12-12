package com.booki.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;

@Data
@AllArgsConstructor
public class UserResponse {
    private Long id;
    private String email;
    private String name;
    private Instant createdAt;
    /** What this user explicitly set, if anything — null means "using the app's global default". */
    private String defaultReportEmail;
    /** defaultReportEmail if set, else the app's global default, else null — what SendReportForm should prefill. */
    private String effectiveReportEmail;
}
