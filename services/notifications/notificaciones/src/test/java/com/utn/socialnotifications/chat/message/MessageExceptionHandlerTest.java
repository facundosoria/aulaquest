package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class MessageExceptionHandlerTest {

    private final MessageExceptionHandler handler = new MessageExceptionHandler();

    @Test
    void twoSendsWithTheSameClientIdAtTheSameTimeAreAConflictTheClientCanRetry() {
        DataIntegrityViolationException race = new DataIntegrityViolationException("could not execute",
                new IllegalStateException("duplicate key value violates unique constraint "
                        + "\"uk_chat_message_client_id\""));

        ResponseEntity<ProblemDetail> response = handler.duplicate(race, new MockHttpServletRequest());

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("ALREADY_IN_PROGRESS", response.getBody().getProperties().get("reason"));
        assertEquals("NOTIFICATIONS_CHAT_SEND_IN_PROGRESS", response.getBody().getProperties().get("code"));
    }

    @Test
    void aSenderOverTheLimitGets429WithTheSecondsToWait() {
        ResponseEntity<ProblemDetail> response = handler.rateLimited(new RateLimitedException(7),
                new MockHttpServletRequest());

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
        assertEquals("RATE_LIMITED", response.getBody().getProperties().get("reason"));
        assertEquals("NOTIFICATIONS_CHAT_RATE_LIMITED", response.getBody().getProperties().get("code"));
        assertEquals(Map.of("retryAfterSeconds", 7L), response.getBody().getProperties().get("params"));
        assertEquals("7", response.getHeaders().getFirst("Retry-After"));
    }

    @Test
    void anyOtherIntegrityViolationIsNotHiddenAsAConflict() {
        DataIntegrityViolationException other = new DataIntegrityViolationException("could not execute",
                new IllegalStateException("null value in column \"content\""));

        ResponseEntity<ProblemDetail> response = handler.duplicate(other, new MockHttpServletRequest());

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("INTERNAL_ERROR", response.getBody().getProperties().get("code"));
        assertFalse(String.valueOf(response.getBody().getDetail()).contains("content"));
    }
}
