package com.booki.voice;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiVoiceCredentialsTest {

    private HttpServer server;
    private final AtomicInteger probes = new AtomicInteger();

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private String providerAnswering(int status) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            probes.incrementAndGet();
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @Test
    void aRejectedKeyIsNotUsable() throws IOException {
        var credentials = new OpenAiVoiceCredentials("sk-dead", providerAnswering(401), Clock.systemUTC());

        assertThat(credentials.isConfigured()).isTrue();
        assertThat(credentials.isUsable()).isFalse();
    }

    @Test
    void anAcceptedKeyIsUsableAndCheckedOnlyOncePerWindow() throws IOException {
        var credentials = new OpenAiVoiceCredentials("sk-good", providerAnswering(200), Clock.systemUTC());

        assertThat(credentials.isUsable()).isTrue();
        assertThat(credentials.isUsable()).isTrue();
        assertThat(probes).hasValue(1);
    }

    @Test
    void anOutageDoesNotTurnVoiceOff() throws IOException {
        var credentials = new OpenAiVoiceCredentials("sk-good", providerAnswering(503), Clock.systemUTC());

        assertThat(credentials.isUsable()).isTrue();
    }

    @Test
    void noKeyIsNeverUsableAndNeverProbed() throws IOException {
        var credentials = new OpenAiVoiceCredentials("", providerAnswering(200), Clock.systemUTC());

        assertThat(credentials.isUsable()).isFalse();
        assertThat(probes).hasValue(0);
    }

    @Test
    void aRealCallRejectedWith401TurnsVoiceOffUntilTheRecheck() throws IOException {
        var clock = new MutableClock(Instant.parse("2026-12-12T10:00:00Z"));
        var credentials = new OpenAiVoiceCredentials("sk-good", providerAnswering(200), clock);
        assertThat(credentials.isUsable()).isTrue();

        credentials.recordFailure(WebClientResponseException.create(
                HttpStatus.UNAUTHORIZED, "Unauthorized", HttpHeaders.EMPTY, new byte[0], null, null));
        assertThat(credentials.isUsable()).isFalse();

        clock.now = clock.now.plus(OpenAiVoiceCredentials.RECHECK_AFTER).plusSeconds(1);
        assertThat(credentials.isUsable()).as("a fixed key comes back after the recheck").isTrue();
    }

    private static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
