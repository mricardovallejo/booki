package com.booki.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class MessageRequest {

    @NotBlank
    private String message;

    @NotNull
    private String inputType = "TEXT";

    /**
     * Optional skill key (explain/summary/mnemonic/quiz), set by a quick action
     * or a slash command to run that skill directly. Omitted for normal chat,
     * where the agent decides (ADR-035).
     */
    @Pattern(regexp = "explain|summary|mnemonic|quiz", message = "must be one of explain, summary, mnemonic, quiz")
    private String skill;

    /**
     * The shared activity range (same one Quiz/Summary use) — required on
     * every turn, plain chat included. There is exactly one range concept in
     * BooKI; no per-message override.
     */
    @NotNull
    private Integer pageStart;

    @NotNull
    private Integer pageEnd;

    /** physical|editorial; null means "physical". */
    private String pageMode;
}
