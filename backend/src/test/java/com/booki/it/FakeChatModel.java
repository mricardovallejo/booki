package com.booki.it;

import com.booki.ai.AiProvider;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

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
        String reply = delegate.converse(system, history, last.getText());
        return new ChatResponse(List.of(new Generation(new AssistantMessage(reply))));
    }

    /** Tool-capable options, so a ChatClient with tools registered accepts this model. */
    @Override
    public ChatOptions getDefaultOptions() {
        return ToolCallingChatOptions.builder().build();
    }
}
