package com.booki.agent;

import com.booki.ai.ActivityContent;
import com.booki.config.OutboundHttp;
import com.booki.conversation.ConversationFailedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * The one way BooKI calls its agent (ADR-035) — the chat and the quiz skill
 * both go through here: same message order (cacheable), same per-provider
 * cache options, same logging, same failure handling.
 */
@Slf4j
@Component
public class AgentCall {

    static final String UNAVAILABLE =
            "The reading assistant is temporarily unavailable. Please try again in a moment.";
    private static final MimeType PDF = MimeType.valueOf("application/pdf");

    private final AgentChatClients chatClients;

    public AgentCall(AgentChatClients chatClients) {
        this.chatClients = chatClients;
    }

    /**
     * @param what    label for the logs ("chat", "quiz.generate", ...)
     * @param tools   tool object(s) for the model, or null for none
     * @return the reply text, never blank
     * @throws ConversationFailedException (→ 502) on any provider failure or an empty reply
     */
    public String call(String what, String provider, Long sessionId, String agentName, String system,
                       List<Message> history, String user, ActivityContent content, Object tools) {
        List<Message> messages = assemble(system, history, user, content);
        long startedAt = System.currentTimeMillis();
        String answer;
        Usage usage;
        try {
            // A Prompt built from Message objects is sent as is. Text passed through
            // .system(String)/.user(String) would run through the template engine, and
            // a "{" in a PDF or an agent would break rendering.
            ChatClient.ChatClientRequestSpec spec = chatClients.get(provider).prompt(new Prompt(messages));
            if (tools != null) {
                spec.tools(tools);
            }
            chatClients.cacheOptions(provider, sessionId).ifPresent(spec::options);
            ChatResponse response = spec.call().chatResponse();
            answer = response == null || response.getResult() == null ? null : response.getResult().getOutput().getText();
            usage = response == null ? null : response.getMetadata().getUsage();
        } catch (RuntimeException e) {
            log.error("agent.call failed what={} provider={} agent={} durationMs={} cause={}", what, provider,
                    agentName, System.currentTimeMillis() - startedAt, OutboundHttp.describeFailure(e));
            throw new ConversationFailedException(UNAVAILABLE, e);
        }
        if (answer == null || answer.isBlank()) {
            throw new ConversationFailedException(UNAVAILABLE, new IllegalStateException("Empty reply from " + provider));
        }
        // native= is the provider's own usage: cache_read_input_tokens (Claude) or cached_tokens
        // (OpenAI/Kimi) growing from the second turn on means the prompt cache is working.
        log.info("agent.call ok what={} provider={} agent={} durationMs={} inputTokens={} native={}", what, provider,
                agentName, System.currentTimeMillis() - startedAt,
                usage == null ? "-" : usage.getPromptTokens(), usage == null ? "-" : usage.getNativeUsage());
        return answer;
    }

    /** How a streamed reply ended. */
    public record StreamEnd(boolean truncated, Usage usage) {
    }

    private static final Set<String> TRUNCATION_REASONS = Set.of("max_tokens", "length", "MAX_TOKENS", "LENGTH");

    /**
     * Like {@link #call}, for a long reply written as it is generated (a
     * summary): no tools, the long-reply output budget, and every text chunk
     * handed to {@code onDelta} as it arrives. Runs on the caller's thread and
     * returns when the reply is complete.
     *
     * @return whether the model stopped because it ran out of output budget
     * @throws ConversationFailedException on any provider failure — chunks
     *         already delivered stay delivered; the caller decides what to keep
     */
    public StreamEnd stream(String what, String provider, Long sessionId, String agentName, String system,
                            List<Message> history, String user, ActivityContent content, Consumer<String> onDelta) {
        List<Message> messages = assemble(system, history, user, content);
        long startedAt = System.currentTimeMillis();
        AtomicBoolean truncated = new AtomicBoolean();
        AtomicReference<Usage> usage = new AtomicReference<>();
        try {
            ChatClient.ChatClientRequestSpec spec = chatClients.get(provider).prompt(new Prompt(messages));
            chatClients.longReplyOptions(provider, sessionId).ifPresent(spec::options);
            spec.stream().chatResponse()
                    .doOnNext(chunk -> {
                        if (chunk.getResult() == null) {
                            return;
                        }
                        String text = chunk.getResult().getOutput().getText();
                        if (text != null && !text.isEmpty()) {
                            onDelta.accept(text);
                        }
                        var metadata = chunk.getResult().getMetadata();
                        if (metadata.getFinishReasonCategory() == FinishReasonCategory.TRUNCATED
                                || TRUNCATION_REASONS.contains(String.valueOf(metadata.getFinishReason()))) {
                            truncated.set(true);
                        }
                        if (chunk.getMetadata() != null && chunk.getMetadata().getUsage() != null
                                && chunk.getMetadata().getUsage().getPromptTokens() != null
                                && chunk.getMetadata().getUsage().getPromptTokens() > 0) {
                            usage.set(chunk.getMetadata().getUsage());
                        }
                    })
                    .blockLast();
        } catch (RuntimeException e) {
            log.error("agent.stream failed what={} provider={} agent={} durationMs={} cause={}", what, provider,
                    agentName, System.currentTimeMillis() - startedAt, OutboundHttp.describeFailure(e));
            throw new ConversationFailedException(UNAVAILABLE, e);
        }
        Usage u = usage.get();
        log.info("agent.stream ok what={} provider={} agent={} durationMs={} truncated={} inputTokens={} native={}",
                what, provider, agentName, System.currentTimeMillis() - startedAt, truncated.get(),
                u == null ? "-" : u.getPromptTokens(), u == null ? "-" : u.getNativeUsage());
        return new StreamEnd(truncated.get(), u);
    }

    /**
     * The message list, ordered for prompt caching (providers cache by prefix):
     * system → [the PDF of the active pages] → history → this turn. The PDF goes
     * up front, not on the current message, so it's part of the cached prefix
     * instead of being re-sent at full price every turn. It's a user message
     * plus a short assistant acknowledgement. The history is kept whole, even
     * when it starts with a BooKI-only turn (a summary saved to the chat):
     * Anthropic merges consecutive same-role turns and OpenAI doesn't require
     * alternation, so dropping it would only lose context.
     */
    public static List<Message> assemble(String system, List<Message> history, String user, ActivityContent content) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(system));
        if (content instanceof ActivityContent.DocumentReference doc) {
            String range = doc.startPage() + "-" + doc.endPage();
            messages.add(UserMessage.builder()
                    .text("The reader's active pages (" + range + ") are attached as a PDF.")
                    .media(new Media(PDF, new ByteArrayResource(doc.pdfBytes())))
                    .build());
            messages.add(new AssistantMessage("I have pages " + range + "."));
        }
        messages.addAll(history);
        messages.add(new UserMessage(user));
        return messages;
    }
}
