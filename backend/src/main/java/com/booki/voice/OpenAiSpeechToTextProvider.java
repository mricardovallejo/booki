package com.booki.voice;

import com.booki.config.OutboundHttp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;

/**
 * Speech-to-text via OpenAI's {@code /audio/transcriptions} (Whisper). The wire
 * format is OpenAI-specific but the {@link SpeechToTextProvider} interface is
 * not — a Google/Azure/Deepgram implementation slots in the same way.
 *
 * <p>Inactive (returns {@code isConfigured() == false}, throws on use) when no
 * API key is set, so a deployment without a voice key simply falls back to the
 * browser recognizer.
 */
@Slf4j
@Component
public class OpenAiSpeechToTextProvider implements SpeechToTextProvider {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WebClient webClient;
    private final String model;
    /** Host of the base URL — this client also serves OpenAI-compatible APIs (e.g. Groq), so "openai" could be wrong. */
    private final String provider;
    private final boolean configured;
    private final OpenAiVoiceCredentials credentials;

    public OpenAiSpeechToTextProvider(
            @Value("${booki.voice.openai.api-key:}") String apiKey,
            @Value("${booki.voice.openai.base-url:https://api.openai.com/v1}") String baseUrl,
            @Value("${booki.voice.openai.stt-model:whisper-1}") String model,
            OpenAiVoiceCredentials credentials) {
        this.configured = apiKey != null && !apiKey.isBlank();
        this.credentials = credentials;
        this.model = model;
        this.provider = URI.create(baseUrl).getHost();
        this.webClient = WebClient.builder()
                .clientConnector(OutboundHttp.connector())
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + (apiKey == null ? "" : apiKey))
                .build();
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public boolean isAvailable() {
        return configured && credentials.isUsable();
    }

    @Override
    public Transcript transcribe(byte[] audio, String contentType, String language) {
        if (!configured) {
            throw new VoiceProviderException("stt", "no OpenAI API key configured", null);
        }
        String mime = normalizeMime(contentType);

        MultipartBodyBuilder form = new MultipartBodyBuilder();
        form.part("file", new NamedByteArrayResource(audio, "audio" + extensionFor(mime)))
                .contentType(MediaType.parseMediaType(mime));
        form.part("model", model);
        form.part("response_format", "json");
        if (language != null && !language.isBlank()) {
            form.part("language", language);
        }

        long startedAt = System.currentTimeMillis();
        try {
            String response = webClient.post()
                    .uri("/audio/transcriptions")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(BodyInserters.fromMultipartData(form.build()))
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(OutboundHttp.CALL_TIMEOUT)
                    .block();
            JsonNode root = JSON.readTree(response);
            String text = root.path("text").asString();
            if (text == null || text.isBlank()) {
                throw new VoiceProviderException("stt", "transcript was empty", null);
            }
            log.info("STT call completed provider={} model={} durationMs={}",
                    provider, model, System.currentTimeMillis() - startedAt);
            return new Transcript(text.strip());
        } catch (VoiceProviderException e) {
            throw e;
        } catch (Exception e) {
            log.error("STT call failed provider={} model={} durationMs={} cause={}",
                    provider, model, System.currentTimeMillis() - startedAt, OutboundHttp.describeFailure(e), e);
            credentials.recordFailure(e);
            throw new VoiceProviderException("stt", e);
        }
    }

    private static final java.util.Set<String> ALLOWED_MIME = java.util.Set.of(
            "audio/webm", "audio/ogg", "audio/mp4", "audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav");

    /** Keep only the media type, drop parameters, and reject anything not on the allowlist. */
    private static String normalizeMime(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return "audio/webm";
        }
        String base = contentType.split(";", 2)[0].trim().toLowerCase();
        if (!ALLOWED_MIME.contains(base)) {
            throw new VoiceProviderException("stt", "unsupported audio type: " + base, null);
        }
        return base;
    }

    private static String extensionFor(String mime) {
        String base = mime.toLowerCase();
        if (base.contains("webm")) return ".webm";
        if (base.contains("ogg")) return ".ogg";
        if (base.contains("mp4") || base.contains("m4a")) return ".m4a";
        if (base.contains("mpeg") || base.contains("mp3")) return ".mp3";
        if (base.contains("wav")) return ".wav";
        return ".webm";
    }

    /** ByteArrayResource with a filename — the multipart {@code file} part needs one for the API to accept it. */
    private static final class NamedByteArrayResource extends ByteArrayResource {
        private final String filename;

        NamedByteArrayResource(byte[] bytes, String filename) {
            super(bytes);
            this.filename = filename;
        }

        @Override
        public String getFilename() {
            return filename;
        }
    }
}
