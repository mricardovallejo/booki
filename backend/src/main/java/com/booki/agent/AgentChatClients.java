package com.booki.agent;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * One {@link ChatClient} per provider, built once at startup — a ChatClient is
 * immutable and thread-safe, so it's shared by every session on that provider.
 * Keys come from the {@code <key>ChatModel} bean names ("claude", "openai",
 * "kimi", "ollama"; tests add "fake"). A session's {@code aiProvider} picks
 * one; null or unknown falls back to {@code booki.ai.default-provider}.
 */
@Slf4j
@Component
public class AgentChatClients {

    private static final String SUFFIX = "ChatModel";

    /** Providers that read the PDF slice itself; the others get extracted text (ADR-025/028). */
    private static final Set<String> READS_PDF = Set.of("claude", "openai");

    private final Map<String, ChatClient> clients = new TreeMap<>();
    /** OpenAI and Kimi: automatic prefix caching, helped by a per-session cache key. */
    private final Set<String> openAiCompatible = new HashSet<>();
    private final Set<String> anthropic = new HashSet<>();

    /** Output budget for a long reply (a summary of many pages) — chat replies keep the model default. */
    public static final int LONG_REPLY_MAX_TOKENS = 32000;
    private final String defaultProvider;

    public AgentChatClients(Map<String, ChatModel> chatModels,
                            @Value("${booki.ai.default-provider}") String defaultProvider) {
        chatModels.forEach((beanName, model) -> {
            String key = beanName.endsWith(SUFFIX) ? beanName.substring(0, beanName.length() - SUFFIX.length()) : beanName;
            clients.put(key, ChatClient.builder(model).build());
            if (model instanceof OpenAiChatModel) {
                openAiCompatible.add(key);
            }
            if (model instanceof AnthropicChatModel) {
                anthropic.add(key);
            }
        });
        this.defaultProvider = defaultProvider;
        log.info("agent.clients providers={} default={}", clients.keySet(), defaultProvider);
    }

    public String resolveName(String requested) {
        return requested != null && clients.containsKey(requested) ? requested : defaultProvider;
    }

    public ChatClient get(String requested) {
        ChatClient client = clients.get(resolveName(requested));
        if (client == null) {
            throw new IllegalStateException("No chat client for provider " + resolveName(requested));
        }
        return client;
    }

    /**
     * Per-request options for prompt caching, when the provider wants any.
     * Claude needs none here (its cache breakpoints are default options, see
     * AiClientsConfig); OpenAI and Kimi cache automatically by prefix, and a
     * stable {@code prompt_cache_key} per session keeps a session's turns on the
     * same cache; Ollama: nothing (dev only).
     */
    public Optional<OpenAiChatOptions.Builder> cacheOptions(String requested, Long sessionId) {
        if (!openAiCompatible.contains(resolveName(requested))) {
            return Optional.empty();
        }
        return Optional.of(OpenAiChatOptions.builder().promptCacheKey("booki-session-" + sessionId));
    }

    /**
     * Per-request options for a long reply: the larger output budget, plus the
     * cache key where the provider takes one. Empty for providers that keep
     * their defaults (Ollama, test fakes).
     */
    public Optional<ChatOptions.Builder<?>> longReplyOptions(String requested, Long sessionId) {
        String name = resolveName(requested);
        if (openAiCompatible.contains(name)) {
            return Optional.of(OpenAiChatOptions.builder()
                    .promptCacheKey("booki-session-" + sessionId)
                    .maxTokens(LONG_REPLY_MAX_TOKENS));
        }
        if (anthropic.contains(name)) {
            return Optional.of(AnthropicChatOptions.builder().maxTokens(LONG_REPLY_MAX_TOKENS));
        }
        return Optional.empty();
    }

    public boolean readsPdf(String requested) {
        return READS_PDF.contains(resolveName(requested));
    }
}
