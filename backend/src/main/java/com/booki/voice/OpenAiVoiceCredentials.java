package com.booki.voice;

import com.booki.config.OutboundHttp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Whether the voice API key actually works, not just whether one is set.
 *
 * <p>A key that is present but rejected (expired, revoked, out of credit) used
 * to make the frontend pick cloud voice and fail on every turn, on every
 * device. Now the key is checked with a cheap {@code GET /models} the first
 * time capabilities are asked for, and any 401/403 from a real STT/TTS call
 * marks it rejected too. Capabilities then report cloud voice as unavailable
 * and the frontend falls back to the browser's own speech. A network error
 * proves nothing about the key, so it never disables voice by itself.
 */
@Slf4j
@Component
public class OpenAiVoiceCredentials {

    /** How long a verdict on the key is trusted before checking again. */
    static final Duration RECHECK_AFTER = Duration.ofMinutes(10);
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(5);

    private final boolean configured;
    private final WebClient webClient;
    private final Clock clock;

    private volatile Boolean accepted;
    private volatile Instant checkedAt = Instant.EPOCH;

    @Autowired
    public OpenAiVoiceCredentials(
            @Value("${booki.voice.openai.api-key:}") String apiKey,
            @Value("${booki.voice.openai.base-url:https://api.openai.com/v1}") String baseUrl) {
        this(apiKey, baseUrl, Clock.systemUTC());
    }

    OpenAiVoiceCredentials(String apiKey, String baseUrl, Clock clock) {
        this.configured = apiKey != null && !apiKey.isBlank();
        this.clock = clock;
        this.webClient = WebClient.builder()
                .clientConnector(OutboundHttp.connector())
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + (apiKey == null ? "" : apiKey))
                .build();
    }

    public boolean isConfigured() {
        return configured;
    }

    /** A key is set and the provider has not rejected it (checked at most every {@link #RECHECK_AFTER}). */
    public boolean isUsable() {
        if (!configured) {
            return false;
        }
        Boolean verdict = accepted;
        if (verdict != null && clock.instant().isBefore(checkedAt.plus(RECHECK_AFTER))) {
            return verdict;
        }
        return probe();
    }

    /** Record what a real STT/TTS call learned: a 401/403 means the key is no good. */
    public void recordFailure(Throwable failure) {
        if (isRejection(failure)) {
            remember(false);
            log.warn("voice.credentials rejected by the provider; cloud voice off, browser voice takes over");
        }
    }

    private synchronized boolean probe() {
        if (accepted != null && clock.instant().isBefore(checkedAt.plus(RECHECK_AFTER))) {
            return accepted;
        }
        try {
            webClient.get().uri("/models").retrieve().toBodilessEntity().timeout(PROBE_TIMEOUT).block();
            remember(true);
            return true;
        } catch (Exception e) {
            if (isRejection(e)) {
                remember(false);
                log.warn("voice.credentials rejected ({}); cloud voice off, browser voice takes over",
                        OutboundHttp.describeFailure(e));
                return false;
            }
            // Unknown (network, timeout, 5xx): don't turn voice off over it, and ask again next time.
            log.info("voice.credentials check inconclusive ({}); keeping cloud voice", OutboundHttp.describeFailure(e));
            return true;
        }
    }

    private void remember(boolean verdict) {
        accepted = verdict;
        checkedAt = clock.instant();
    }

    private static boolean isRejection(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof WebClientResponseException rejected) {
                int status = rejected.getStatusCode().value();
                return status == 401 || status == 403;
            }
        }
        return false;
    }
}
