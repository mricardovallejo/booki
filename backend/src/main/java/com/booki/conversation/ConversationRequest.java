package com.booki.conversation;

import com.booki.domain.Message;
import com.booki.domain.PageMode;

/**
 * A single inbound conversational turn, decoupled from how it arrived.
 *
 * <p>Text chat, quick-action buttons and (later) transcribed voice all build
 * one of these and hand it to {@link ConversationEngine}. The engine never
 * learns whether the transport was REST, SSE or a future WebSocket.
 *
 * @param skill          optional skill key (e.g. {@code "summary"}) set by a
 *                       quick action or a slash command: that skill's
 *                       instructions go with this turn. When {@code null} the
 *                       agent decides (ADR-035).
 * @param pageStart      the shared activity range — required on every turn,
 *                       plain chat included; there is exactly one range concept
 *                       in BooKI, no per-message override.
 * @param pageEnd        see {@code pageStart}.
 * @param pageMode       whether pageStart/pageEnd are physical or editorial page
 *                       numbers; null means physical (see ADR-030).
 */
public record ConversationRequest(
        Long userId,
        Long sessionId,
        String text,
        Message.InputType inputType,
        String skill,
        Integer pageStart,
        Integer pageEnd,
        PageMode pageMode) {

    public ConversationRequest {
        if (inputType == null) {
            inputType = Message.InputType.TEXT;
        }
        if (pageMode == null) {
            pageMode = PageMode.PHYSICAL;
        }
    }

    /** Turn with no explicit skill — the agent decides. */
    public ConversationRequest(Long userId, Long sessionId, String text, Message.InputType inputType,
                               Integer pageStart, Integer pageEnd, PageMode pageMode) {
        this(userId, sessionId, text, inputType, null, pageStart, pageEnd, pageMode);
    }
}
