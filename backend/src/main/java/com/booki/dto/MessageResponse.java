package com.booki.dto;

import com.booki.domain.Message;
import lombok.Data;

import java.time.Instant;

@Data
public class MessageResponse {
    private Long id;
    private String speaker;
    private String inputType;
    private String message;
    private Instant createdAt;

    /** The skill this turn ran (explain/summary/mnemonic/quiz), or null. A summary can be saved as a PDF. */
    private String skill;

    public static MessageResponse of(Message message) {
        MessageResponse response = new MessageResponse();
        response.setId(message.getId());
        response.setSpeaker(message.getSpeaker().name());
        response.setInputType(message.getInputType().name());
        response.setMessage(message.getMessage());
        response.setCreatedAt(message.getCreatedAt());
        response.setSkill(message.getSkill() != null ? message.getSkill().wire() : null);
        return response;
    }
}
