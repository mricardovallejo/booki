package com.booki.it;

import com.booki.dto.MessageRequest;
import com.booki.dto.MessageResponse;
import com.booki.dto.SessionRequest;
import com.booki.dto.SessionResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prompt caching, end to end and without a key: the real conversation pipeline
 * (session, PDF slice of the active pages, agent system prompt, history, skill
 * instructions, language reminder) talking to BooKI's real Claude client, which
 * is pointed at {@link AnthropicCacheSimulator}. From the second turn on, the
 * whole previous request must come back from cache — anything that changes a
 * byte of the prefix between turns (a clock-seeded PDF /ID, a history message
 * stored differently from how it was sent, a date in the system prompt...)
 * fails here instead of in production.
 */
class PromptCacheIT extends IntegrationTestBase {

    private static final AnthropicCacheSimulator CLAUDE = new AnthropicCacheSimulator();

    @DynamicPropertySource
    static void claudeAtTheSimulator(DynamicPropertyRegistry registry) {
        registry.add("booki.ai.claude.base-url", CLAUDE::baseUrl);
        registry.add("booki.ai.claude.api-key", () -> "test-key");
    }

    @AfterAll
    static void stopSimulator() {
        CLAUDE.close();
    }

    @Test
    void fromTheSecondTurnTheWholePreviousRequestIsReadFromCache() {
        AuthData user = register(uniqueEmail("cache"));
        Long sessionId = claudeSession(user, uploadThreePageDocument(user));
        int before = CLAUDE.usages().size();

        send(user, sessionId, "/resumen", "summary");   // a skill turn: instructions appended to the message
        send(user, sessionId, "What does page two say about hives?", null);
        send(user, sessionId, "And page three?", null);

        List<AnthropicCacheSimulator.Usage> turns = CLAUDE.usages().subList(before, CLAUDE.usages().size());
        assertThat(turns).hasSize(3);
        for (int i = 0; i < turns.size(); i++) {
            AnthropicCacheSimulator.Usage u = turns.get(i);
            System.out.printf("prompt-cache turn %d: total=%d read=%d written=%d uncached=%d%n",
                    i + 1, u.total(), u.cacheReadInputTokens(), u.cacheCreationInputTokens(), u.inputTokens());
        }

        // Turn 1 writes the cache: tools, system, the PDF and the message.
        assertThat(turns.get(0).cacheReadInputTokens()).isZero();
        assertThat(turns.get(0).cacheCreationInputTokens()).isPositive();
        // Every later turn reads back everything the previous turn cached and
        // writes only what is new (the previous reply and this message).
        for (int i = 1; i < turns.size(); i++) {
            AnthropicCacheSimulator.Usage previous = turns.get(i - 1);
            AnthropicCacheSimulator.Usage current = turns.get(i);
            assertThat(current.cacheReadInputTokens())
                    .as("turn %d reads the whole prefix cached by turn %d; %s", i + 1, i,
                            CLAUDE.divergence(before + i))
                    .isEqualTo(previous.cacheReadInputTokens() + previous.cacheCreationInputTokens());
            assertThat(current.cacheCreationInputTokens())
                    .as("turn %d writes only the new tail", i + 1)
                    .isLessThan(current.cacheReadInputTokens() / 2);
        }
    }

    private Long claudeSession(AuthData user, Long documentId) {
        SessionRequest request = new SessionRequest();
        request.setDocumentId(documentId);
        request.setStartPage(1);
        request.setEndPage(3);
        request.setLanguage("es");
        request.setAiProvider("claude");
        var response = rest.exchange("/api/sessions", HttpMethod.POST,
                new HttpEntity<>(request, auth(user.token())), SessionResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().getAiProvider()).isEqualTo("claude");
        return response.getBody().getId();
    }

    private void send(AuthData user, Long sessionId, String text, String skill) {
        MessageRequest message = new MessageRequest();
        message.setMessage(text);
        message.setSkill(skill);
        message.setPageStart(1);
        message.setPageEnd(3);
        var reply = rest.exchange("/api/sessions/" + sessionId + "/messages", HttpMethod.POST,
                new HttpEntity<>(message, auth(user.token())), MessageResponse.class);
        assertThat(reply.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }
}
