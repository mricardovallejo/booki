package com.booki.it;

import com.booki.ai.AiProvider;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The Spring AI side of the test boundary: a {@link ChatModel} that hands every
 * call to {@link FakeAiProvider}, so agent turns are recorded and scripted
 * exactly like the legacy provider calls (system prompt, history, user message).
 * The raw {@link Prompt}s are kept too, to assert on tools and attached media.
 */
public class FakeChatModel implements ChatModel {

    private final FakeAiProvider delegate;
    private final List<Prompt> prompts = new CopyOnWriteArrayList<>();

    public FakeChatModel(FakeAiProvider delegate) {
        this.delegate = delegate;
    }

    public List<Prompt> prompts() {
        return prompts;
    }

    public void clear() {
        prompts.clear();
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(reply(prompt)))));
    }

    /**
     * The same reply in two chunks. A scripted reply ending with
     * {@link AiProvider#CUT_OFF_NOTICE} is streamed without it and finishes
     * with reason {@code max_tokens}, as a real provider does when it runs out
     * of output budget — so the backend's own truncation handling runs.
     */
    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        String reply = reply(prompt);
        String finish = "end_turn";
        if (reply.endsWith(AiProvider.CUT_OFF_NOTICE)) {
            reply = reply.substring(0, reply.length() - AiProvider.CUT_OFF_NOTICE.length());
            finish = "max_tokens";
        }
        int half = reply.length() / 2;
        ChatResponse first = new ChatResponse(List.of(new Generation(new AssistantMessage(reply.substring(0, half)))));
        ChatResponse last = new ChatResponse(List.of(new Generation(new AssistantMessage(reply.substring(half)),
                ChatGenerationMetadata.builder().finishReason(finish).build())));
        return Flux.just(first, last);
    }

    private String reply(Prompt prompt) {
        prompts.add(prompt);
        String system = prompt.getSystemMessages().stream().map(Message::getText)
                .reduce((a, b) -> a + "\n\n" + b).orElse("");
        List<Message> conversation = prompt.getInstructions().stream()
                .filter(m -> m.getMessageType() != MessageType.SYSTEM).toList();
        UserMessage last = prompt.getUserMessage();
        List<AiProvider.Message> history = new ArrayList<>();
        for (Message m : conversation.subList(0, Math.max(0, conversation.size() - 1))) {
            history.add(new AiProvider.Message(m.getMessageType() == MessageType.USER ? "user" : "assistant", m.getText()));
        }
        return delegate.converse(system, history, last.getText());
    }

    /**
     * Tool-capable options. ChatClient reads {@code getOptions()} and only
     * attaches the request's tools when these are {@link ToolCallingChatOptions}
     * — as the real providers' options are.
     */
    @Override
    public ChatOptions getOptions() {
        return ToolCallingChatOptions.builder().build();
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return getOptions();
    }

    /** Names of the tools offered to the model in the last call. */
    public List<String> lastToolNames() {
        if (prompts.isEmpty() || !(prompts.getLast().getOptions() instanceof ToolCallingChatOptions options)) {
            return List.of();
        }
        return options.getToolCallbacks().stream().map(t -> t.getToolDefinition().name()).toList();
    }
}
