package com.booki.config;

import com.booki.ai.AiProviderException;
import com.booki.conversation.ConversationFailedException;
import com.booki.voice.VoiceTranscriptionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Every handler here returns the same {@code {"error": "..."}} shape the
 * mock backend and the OpenAPI contract (docs/openapi.yaml) use, instead of
 * Spring's default ProblemDetail — the frontend reads {@code error} directly
 * off the response body (see LoginPage.tsx's error handling).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * An AI provider failed to produce a genuine response. Surfaced as 502 with
     * a neutral message — the real cause is logged, never sent to the client and
     * never persisted as a BooKI answer.
     */
    @ExceptionHandler({ConversationFailedException.class, AiProviderException.class})
    public ResponseEntity<Map<String, String>> handleAiUnavailable(RuntimeException ex) {
        log.warn("AI provider unavailable", ex);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(error("The reading assistant is temporarily unavailable. Please try again in a moment."));
    }

    /**
     * Voice input could not be transcribed. 502 with a plain message — the
     * reader can retry or switch to typing. A failed reply synthesis (TTS) does
     * not reach here; that turn degrades to text-only.
     */
    @ExceptionHandler(VoiceTranscriptionException.class)
    public ResponseEntity<Map<String, String>> handleVoiceTranscription(VoiceTranscriptionException ex) {
        log.warn("Voice transcription failed", ex);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(error(ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .orElse("Invalid request");
        log.warn("Validation failed: {}", message);
        return ResponseEntity.badRequest().body(error(message));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException ex) {
        log.warn("Bad request: {}", ex.getMessage());
        return ResponseEntity.badRequest().body(error(ex.getMessage()));
    }

    /** Ownership refusals from services (e.g. editing the system agent) — 403, not a 500. */
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<Map<String, String>> handleAccessDenied(
            org.springframework.security.access.AccessDeniedException ex) {
        log.warn("Forbidden: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error(ex.getMessage()));
    }

    @ExceptionHandler(org.springframework.security.authentication.BadCredentialsException.class)
    public ResponseEntity<Map<String, String>> handleBadCredentials(
            org.springframework.security.authentication.BadCredentialsException ex) {
        log.warn("Login attempt rejected: bad credentials");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(error(ex.getMessage()));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Map<String, String>> handleMissingPart(MissingServletRequestPartException ex) {
        log.warn("Missing required part: {}", ex.getRequestPartName());
        return ResponseEntity.badRequest().body(error("'" + ex.getRequestPartName() + "' is required"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        log.warn("Upload rejected: exceeds max size");
        return ResponseEntity.badRequest().body(error("File is too large"));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(NoSuchElementException ex) {
        log.warn("Not found: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("Resource not found"));
    }

    /**
     * The database rejected a statement or could not be reached (a transaction
     * that can't get a connection is a TransactionException, not a
     * DataAccessException). Same neutral 500 as any other unexpected error, with
     * its own searchable log line.
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<Map<String, String>> handleDatabase(RuntimeException ex) {
        log.error("db.error type={} sqlState={} cause={}",
                ex.getClass().getSimpleName(), sqlState(ex), OutboundHttp.describeFailure(ex), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error("Something went wrong on our side. Please try again."));
    }

    private static String sqlState(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    /**
     * Anything not handled above. The real exception (which can carry internal
     * detail — bucket names, class names, file paths) is logged server-side; the
     * client only ever sees a fixed, neutral message.
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, String>> handleRuntime(RuntimeException ex) {
        log.error("Unexpected error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error("Something went wrong on our side. Please try again."));
    }

    private Map<String, String> error(String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("error", message == null ? "Unexpected error" : message);
        return body;
    }
}
