package com.booki.conversation;

import com.booki.agent.AgentPromptBuilder;
import com.booki.ai.ActivityContent;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MessageAssemblyTest {

    private static final AgentPromptBuilder.AgentPrompt TEXTS = new AgentPromptBuilder.AgentPrompt("SYSTEM", "NOW");

    @Test
    void pdfGoesRightAfterTheSystemPromptNotOnTheCurrentTurn() {
        List<Message> history = List.of(new UserMessage("q1"), new AssistantMessage("a1"));
        List<Message> messages = ConversationEngine.assemble(TEXTS, history,
                new ActivityContent.DocumentReference(new byte[]{1, 2}, 3, 4));

        assertThat(messages).extracting(Message::getMessageType).containsExactly(
                MessageType.SYSTEM, MessageType.USER, MessageType.ASSISTANT,
                MessageType.USER, MessageType.ASSISTANT, MessageType.USER);
        assertThat(((UserMessage) messages.get(1)).getMedia()).hasSize(1);
        assertThat(messages.get(1).getText()).contains("3-4");
        assertThat(((UserMessage) messages.getLast()).getMedia()).isEmpty();
        assertThat(messages.getLast().getText()).isEqualTo("NOW");
    }

    @Test
    void textProvidersGetNoDocumentMessages() {
        List<Message> messages = ConversationEngine.assemble(TEXTS, List.of(), new ActivityContent.PlainText("pages"));
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
    }

    @Test
    void historyStartingWithABookiOnlyTurnIsKept() {
        // e.g. a summary saved to the chat: it must stay, so later turns know about it.
        List<Message> history = List.of(new AssistantMessage("Summary of the pages."), new UserMessage("q"));
        List<Message> messages = ConversationEngine.assemble(TEXTS, history,
                new ActivityContent.DocumentReference(new byte[]{1}, 1, 1));
        assertThat(messages.get(3).getText()).isEqualTo("Summary of the pages.");
    }
}
