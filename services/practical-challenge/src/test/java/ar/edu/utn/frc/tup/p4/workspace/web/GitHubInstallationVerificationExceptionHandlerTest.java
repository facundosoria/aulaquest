package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException.Reason;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationVerificationProblem;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/** The narrow problem mapping of the GitHub App installation verification endpoint. */
class GitHubInstallationVerificationExceptionHandlerTest {

    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    private static final String RETRY_AFTER = "42";

    private static final String RETRY_AFTER_DATE = "Wed, 21 Oct 2026 07:28:00 GMT";

    private final GitHubInstallationVerificationExceptionHandler handler =
            new GitHubInstallationVerificationExceptionHandler();

    @Test
    void mapsEveryReasonToItsFrozenProblemResponse() {
        for (Reason reason : Reason.values()) {
            ResponseEntity<GitHubInstallationVerificationProblem> response =
                    handler.handle(new GitHubInstallationVerificationException(reason));

            assertThat(response.getStatusCode().value()).isEqualTo(reason.status());
            assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
            GitHubInstallationVerificationProblem body = response.getBody();
            assertThat(body).isNotNull();
            assertThat(body.status()).isEqualTo(reason.status());
            assertThat(body.code()).isEqualTo(reason.code());
            assertThat(body.detail()).isEqualTo(reason.detail());
            assertThat(body.type()).isEqualTo(TYPE_PREFIX + reason.code());
            assertThat(body.title()).isEqualTo(HttpStatus.valueOf(reason.status()).getReasonPhrase());
            assertThat(body.retryAfterSeconds()).isNull();
            assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        }
    }

    @Test
    void keepsAValidRetryAfterSecondsHint() {
        ResponseEntity<GitHubInstallationVerificationProblem> response = handler.handle(
                new GitHubInstallationVerificationException(Reason.GITHUB_RATE_LIMITED, " " + RETRY_AFTER + " "));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo(RETRY_AFTER);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().retryAfterSeconds()).isEqualTo(42L);
    }

    @Test
    void keepsAValidRetryAfterHttpDateHint() {
        ResponseEntity<GitHubInstallationVerificationProblem> response = handler.handle(
                new GitHubInstallationVerificationException(Reason.GITHUB_RATE_LIMITED, RETRY_AFTER_DATE));

        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo(RETRY_AFTER_DATE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().retryAfterSeconds()).isNull();
    }

    @Test
    void omitsAnInvalidRetryAfterHint() {
        for (String invalid : new String[] {"soon", "-1", "0.5", "", "42\r\n", "42\r\nX-Injected: 1"}) {
            ResponseEntity<GitHubInstallationVerificationProblem> response = handler.handle(
                    new GitHubInstallationVerificationException(Reason.GITHUB_RATE_LIMITED, invalid));

            assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().retryAfterSeconds()).isNull();
        }
    }

    @Test
    void omitsARetryHintThatDoesNotBelongToARateLimitOutcome() {
        ResponseEntity<GitHubInstallationVerificationProblem> response = handler.handle(
                new GitHubInstallationVerificationException(Reason.GITHUB_UNAVAILABLE, RETRY_AFTER));

        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().retryAfterSeconds()).isNull();
    }
}
