package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the specific verifier failure response.
 */
@Tag("unit")
@DisplayName("Unit tests for GitInstallationVerificationExceptionHandler")
class GitInstallationVerificationExceptionHandlerTest {

    private static final Instant NOW = Instant.parse("2026-10-24T15:00:00Z");

    private final GitInstallationVerificationExceptionHandler handler =
            new GitInstallationVerificationExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    @DisplayName("A retryable failure keeps Retry-After and the stable code in ProblemDetail")
    void handle_retryableFailure_keepsRetryAfterAndCode() {
        // GIVEN
        GitInstallationVerificationException exception = new GitInstallationVerificationException(
                HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited",
                "GitHub temporarily rate limited the verification requests.", true, "120");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/callback");

        // WHEN
        ResponseEntity<ProblemDetail> response = handler.handle(exception, request);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("120", response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
        ProblemDetail problem = response.getBody();
        assertEquals("github_rate_limited", problem.getProperties().get("code"));
        assertEquals("GitHub temporarily rate limited the verification requests.", problem.getDetail());
        assertEquals("/callback", problem.getInstance().toString());
        assertEquals("2026-10-24T15:00:00Z", problem.getProperties().get("timestamp"));
        assertEquals("Service Unavailable", problem.getProperties().get("error"));
        assertEquals("GitHub temporarily rate limited the verification requests.",
                problem.getProperties().get("message"));
        assertTrue(exception.isRetryable());
    }

    @Test
    @DisplayName("A terminal failure has no Retry-After and keeps its 400 code")
    void handle_terminalFailure_hasNoRetryAfter() {
        // GIVEN
        GitInstallationVerificationException exception = new GitInstallationVerificationException(
                HttpStatus.BAD_REQUEST, "installation_id_invalid",
                "installation_id must be a positive number", false);

        // WHEN
        ResponseEntity<ProblemDetail> response = handler.handle(exception, new MockHttpServletRequest());

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertFalse(response.getHeaders().containsHeader(HttpHeaders.RETRY_AFTER));
        assertEquals("installation_id_invalid", response.getBody().getProperties().get("code"));
        assertEquals("Bad Request", response.getBody().getProperties().get("error"));
    }
}
