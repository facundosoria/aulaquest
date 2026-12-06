package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

/**
 * Isolated unit test suite for {@link PracticalProblemParser}.
 * Validates confirmed upstream RFC 7807 problems, defensive parsing, and length ceilings.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class PracticalProblemParserTest {

    @Test
    @DisplayName("Parses confirmed student git not configured 422 problem")
    void parsesConfirmedStudentGitNotConfiguredProblem() {
        String json = """
                {
                    "type": "https://tpi.utn.frc/errors/student-git-not-configured",
                    "title": "Student Git Not Configured",
                    "status": 422,
                    "detail": "No personal access token configured",
                    "instance": "/attempts/open",
                    "code": "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED",
                    "timestamp": "2026-10-26T18:00:00Z",
                    "error": "Unprocessable Entity",
                    "message": "Git token required"
                }
                """;

        HttpClientErrorException exception = HttpClientErrorException.create(
                HttpStatus.UNPROCESSABLE_ENTITY, "Unprocessable Entity",
                HttpHeaders.EMPTY, json.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        ProblemDetail problem = PracticalProblemParser.parse(exception);

        assertThat(problem).isNotNull();
        assertThat(problem.getStatus()).isEqualTo(422);
        assertThat(problem.getTitle()).isEqualTo("Student Git Not Configured");
        assertThat(problem.getProperties()).containsEntry("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        assertThat(problem.getProperties()).containsEntry("error", "Unprocessable Entity");
    }

    @Test
    @DisplayName("Parses confirmed bug fix baseline not ready 409 conflict problem")
    void parsesBugFixBaselineNotReadyConflictProblem() {
        String json = """
                {
                    "type": "https://tpi.utn.frc/errors/bug-fix-baseline-not-ready",
                    "title": "Bug Fix Baseline Not Ready",
                    "status": 409,
                    "detail": "Baseline container still compiling",
                    "instance": "/workspaces/prepare",
                    "code": "PRACTICAL_BUG_FIX_BASELINE_NOT_READY",
                    "timestamp": "2026-10-26T18:00:00Z",
                    "error": "Conflict",
                    "message": "Retry after baseline ready",
                    "retry_after_seconds": 30
                }
                """;

        HttpClientErrorException exception = HttpClientErrorException.create(
                HttpStatus.CONFLICT, "Conflict",
                HttpHeaders.EMPTY, json.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        ProblemDetail problem = PracticalProblemParser.parse(exception);

        assertThat(problem).isNotNull();
        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getProperties()).containsEntry("retry_after_seconds", 30L);
    }

    @Test
    @DisplayName("Parses confirmed provider rate limited 429 problem")
    void parsesProviderRateLimitedProblem() {
        String json = """
                {
                    "type": "https://tpi.utn.frc/errors/provider-rate-limited",
                    "title": "Rate Limited",
                    "status": 429,
                    "detail": "GitHub API primary rate limit exceeded",
                    "instance": "/git/repo",
                    "code": "PRACTICAL_GIT_PROVIDER_RATE_LIMITED",
                    "timestamp": "2026-10-26T18:00:00Z",
                    "error": "Too Many Requests",
                    "message": "Limit hit"
                }
                """;

        HttpClientErrorException exception = HttpClientErrorException.create(
                HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests",
                HttpHeaders.EMPTY, json.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        ProblemDetail problem = PracticalProblemParser.parse(exception);

        assertThat(problem).isNotNull();
        assertThat(problem.getStatus()).isEqualTo(429);
        assertThat(problem.getProperties()).containsEntry("code", "PRACTICAL_GIT_PROVIDER_RATE_LIMITED");
    }

    @Test
    @DisplayName("Returns null when response body is empty or blank")
    void returnsNullOnEmptyBody() {
        HttpClientErrorException exception = HttpClientErrorException.create(
                HttpStatus.BAD_REQUEST, "Bad Request",
                HttpHeaders.EMPTY, "".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        assertThat(PracticalProblemParser.parse(exception)).isNull();
    }

    @Test
    @DisplayName("Returns null when body is not valid JSON")
    void returnsNullOnInvalidJson() {
        HttpClientErrorException exception = HttpClientErrorException.create(
                HttpStatus.INTERNAL_SERVER_ERROR, "Server Error",
                HttpHeaders.EMPTY, "<html><body>502 Bad Gateway</body></html>".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);

        assertThat(PracticalProblemParser.parse(exception)).isNull();
    }

    @Test
    @DisplayName("Returns null when problem body exceeds size limit (16KB)")
    void returnsNullOnOversizedBody() {
        String hugeString = "A".repeat(17_000);
        HttpClientErrorException exception = HttpClientErrorException.create(
                HttpStatus.BAD_REQUEST, "Bad Request",
                HttpHeaders.EMPTY, hugeString.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        assertThat(PracticalProblemParser.parse(exception)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UNKNOWN_CODE",
            "PRACTICAL_UNKNOWN_ERROR"
    })
    @DisplayName("Returns null when problem code is not part of KNOWN_PROBLEMS contract")
    void returnsNullOnUnknownProblemCode(String unknownCode) {
        String json = """
                {
                    "type": "https://tpi.utn.frc/errors/unknown-error",
                    "title": "Unknown Error",
                    "status": 400,
                    "detail": "Unknown details",
                    "instance": "/errors",
                    "code": "%s",
                    "timestamp": "2026-10-26T18:00:00Z",
                    "error": "Bad Request",
                    "message": "Unknown"
                }
                """.formatted(unknownCode);

        HttpClientErrorException exception = HttpClientErrorException.create(
                HttpStatus.BAD_REQUEST, "Bad Request",
                HttpHeaders.EMPTY, json.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        assertThat(PracticalProblemParser.parse(exception)).isNull();
    }

    @Test
    @DisplayName("Returns null when status in body does not match HTTP transport status")
    void returnsNullOnStatusMismatch() {
        String json = """
                {
                    "type": "https://tpi.utn.frc/errors/student-git-not-configured",
                    "title": "Student Git Not Configured",
                    "status": 422,
                    "detail": "No personal access token configured",
                    "instance": "/attempts/open",
                    "code": "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED",
                    "timestamp": "2026-10-26T18:00:00Z",
                    "error": "Unprocessable Entity",
                    "message": "Git token required"
                }
                """;

        // Transport is 500, but payload claims 422
        HttpServerErrorException exception = HttpServerErrorException.create(
                HttpStatus.INTERNAL_SERVER_ERROR, "Internal Error",
                HttpHeaders.EMPTY, json.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        assertThat(PracticalProblemParser.parse(exception)).isNull();
    }
}
