package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.client.RestClientResponseException;

/**
 * Reads the pause a 429 response asks for.
 */
public final class RetryAfter {

    /** Pause used when the response does not say how long to wait. */
    static final long DEFAULT_MILLIS = 1000L;

    /** Milliseconds in one second. */
    private static final double MILLIS_PER_SECOND = 1000d;

    /** Parser for a Telegram error body. */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private RetryAfter() {
        // Utility class.
    }

    /**
     * Prefers the Retry-After header, then Telegram's retry_after field.
     *
     * @param error HTTP 429 response.
     * @return pause in milliseconds, at least one second.
     */
    public static long millis(final RestClientResponseException error) {
        long header = headerMillis(error);
        if (header > 0) {
            return header;
        }
        long body = bodyMillis(error);
        if (body > 0) {
            return body;
        }
        return DEFAULT_MILLIS;
    }

    private static long headerMillis(final RestClientResponseException error) {
        if (error.getResponseHeaders() == null) {
            return 0L;
        }
        String header = error.getResponseHeaders().getFirst("Retry-After");
        if (header == null || header.isBlank()) {
            return 0L;
        }
        try {
            return Math.round(Math.ceil(Double.parseDouble(header.trim()) * MILLIS_PER_SECOND));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static long bodyMillis(final RestClientResponseException error) {
        String raw = error.getResponseBodyAsString();
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            JsonNode retry = MAPPER.readTree(raw).path("parameters").path("retry_after");
            if (!retry.isNumber()) {
                return 0L;
            }
            return Math.round(Math.ceil(retry.asDouble() * MILLIS_PER_SECOND));
        } catch (JsonProcessingException ex) {
            return 0L;
        }
    }
}
