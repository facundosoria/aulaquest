package ar.edu.utn.frc.tup.p4.clients;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The verification failure keeps a stable status, code, retryability and an
 * optional Retry-After without ever exposing upstream data.
 */
class GitHubAppInstallationVerificationExceptionTest {

    private static final String CODE = "github_rate_limited";

    private static final String DETAIL = "GitHub rate limited the verification";

    @Test
    void keepsTheStableFailureFields() {
        GitHubAppInstallationVerificationException failure =
                new GitHubAppInstallationVerificationException(
                        HttpStatus.SERVICE_UNAVAILABLE, CODE, DETAIL, true);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatus());
        assertEquals(CODE, failure.getCode());
        assertEquals(true, failure.isRetryable());
        assertEquals(DETAIL, failure.getMessage());
        assertThat(failure.getRetryAfter()).isNull();
    }

    @Test
    void keepsTheRetryAfterHeaderValueVerbatim() {
        GitHubAppInstallationVerificationException failure =
                new GitHubAppInstallationVerificationException(
                        HttpStatus.SERVICE_UNAVAILABLE, CODE, DETAIL, true, "120");

        assertEquals("120", failure.getRetryAfter());
    }

    @Test
    void clearsANullRetryAfter() {
        GitHubAppInstallationVerificationException failure =
                new GitHubAppInstallationVerificationException(
                        HttpStatus.SERVICE_UNAVAILABLE, CODE, DETAIL, true, null);

        assertThat(failure.getRetryAfter()).isNull();
    }

    @Test
    void clearsABlankRetryAfter() {
        GitHubAppInstallationVerificationException blank =
                new GitHubAppInstallationVerificationException(
                        HttpStatus.SERVICE_UNAVAILABLE, CODE, DETAIL, true, "  ");

        assertThat(blank.getRetryAfter()).isNull();
    }
}
