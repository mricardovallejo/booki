package com.booki.config;

import org.springframework.ai.anthropic.AnthropicCacheOptions;
import org.springframework.ai.anthropic.AnthropicCacheStrategy;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * The four Spring AI chat models (ADR-035), built by hand from our own
 * {@code booki.ai.*} properties — no Spring AI starters, so:
 * <ul>
 *   <li>a missing API key never stops the app from starting (the call fails
 *       instead, and the reader sees "temporarily unavailable");</li>
 *   <li>Kimi is just a second OpenAI-compatible model with its own base URL;</li>
 *   <li>Cloud Run keeps its environment variable names.</li>
 * </ul>
 * Bean names end in {@code ChatModel}; {@link com.booki.agent.AgentChatClients}
 * strips the suffix to get the provider key ("claude", "openai", ...) a session
 * stores.
 */
@Configuration
public class AiClientsConfig {

    /** Chat replies; summaries keep their own, longer budget on the legacy path. */
    static final int CHAT_MAX_TOKENS = 4096;
    static final Duration TIMEOUT = Duration.ofSeconds(60);
    /** Placeholder so clients can be built without a key; the provider answers 401. */
    private static final String MISSING_KEY = "missing-api-key";

    /**
     * Claude caches only what the request marks (ADR-035, docs/prompts.md):
     * CONVERSATION_HISTORY puts breakpoints on the tools, the system prompt and
     * the conversation so far — so from the second turn the agent, its skills,
     * the pages and the history are read from cache (~0.1x the input price)
     * and only the new message is paid in full. {@code base-url} is blank in
     * every real setup; tests point it at a local stub.
     */
    @Bean
    ChatModel claudeChatModel(@Value("${booki.ai.claude.api-key:}") String apiKey,
                              @Value("${booki.ai.claude.base-url:}") String baseUrl,
                              @Value("${booki.ai.claude.model}") String model) {
        AnthropicChatOptions.Builder options = AnthropicChatOptions.builder()
                .apiKey(keyOrPlaceholder(apiKey))
                .model(model)
                .maxTokens(CHAT_MAX_TOKENS)
                .timeout(TIMEOUT)
                .cacheOptions(AnthropicCacheOptions.builder()
                        .strategy(AnthropicCacheStrategy.CONVERSATION_HISTORY)
                        .build());
        if (baseUrl != null && !baseUrl.isBlank()) {
            options.baseUrl(baseUrl);
        }
        return AnthropicChatModel.builder().options(options.build()).build();
    }

    @Bean
    ChatModel openaiChatModel(@Value("${booki.ai.openai.api-key:}") String apiKey,
                              @Value("${booki.ai.openai.model}") String model) {
        return openAiCompatible(apiKey, null, model);
    }

    /** Kimi speaks the OpenAI protocol — same client, its own base URL. */
    @Bean
    ChatModel kimiChatModel(@Value("${booki.ai.kimi.api-key:}") String apiKey,
                            @Value("${booki.ai.kimi.base-url}") String baseUrl,
                            @Value("${booki.ai.kimi.model}") String model) {
        return openAiCompatible(apiKey, baseUrl, model);
    }

    /** Dev only (ADR-035): local, no key, no prompt-caching work. */
    @Bean
    ChatModel ollamaChatModel(@Value("${booki.ai.ollama.base-url}") String baseUrl,
                              @Value("${booki.ai.ollama.model}") String model) {
        return OllamaChatModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl(baseUrl).build())
                .options(OllamaChatOptions.builder().model(model).build())
                .build();
    }

    private static ChatModel openAiCompatible(String apiKey, String baseUrl, String model) {
        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder()
                .apiKey(keyOrPlaceholder(apiKey))
                .model(model)
                .maxTokens(CHAT_MAX_TOKENS)
                .timeout(TIMEOUT);
        if (baseUrl != null && !baseUrl.isBlank()) {
            options.baseUrl(baseUrl);
        }
        return OpenAiChatModel.builder().options(options.build()).build();
    }

    private static String keyOrPlaceholder(String apiKey) {
        return apiKey == null || apiKey.isBlank() ? MISSING_KEY : apiKey;
    }
}
