package ar.edu.utn.frc.tup.p4.administration.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Safe failure contract of the installation verifier: status, code, retryable
 * flag, optional Retry-After and a detail that never carries raw upstream data.
 */
@Tag("unit")
@DisplayName("GitInstallationVerificationException")
class GitInstallationVerificationExceptionTest {

    @Test
    @DisplayName("four-argument constructor leaves Retry-After empty")
    void constructorWithoutRetryAfter_anyFailure_hasNoRetryAfter() {
        // GIVEN / WHEN
        GitInstallationVerificationException failure = new GitInstallationVerificationException(
                HttpStatus.BAD_REQUEST, "installation_id_invalid", "The installation id is not valid.", false);

        // THEN
        assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(failure.getCode()).isEqualTo("installation_id_invalid");
        assertThat(failure.isRetryable()).isFalse();
        assertThat(failure.getRetryAfter()).isNull();
        assertThat(failure.getMessage()).isEqualTo("The installation id is not valid.");
    }

    @Test
    @DisplayName("five-argument constructor trims and keeps the Retry-After")
    void constructorWithRetryAfter_validValue_keepsTrimmedValue() {
        // GIVEN / WHEN
        GitInstallationVerificationException failure = new GitInstallationVerificationException(
                HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited", "Rate limited.", true, " 120 ");

        // THEN
        assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(failure.getCode()).isEqualTo("github_rate_limited");
        assertThat(failure.isRetryable()).isTrue();
        assertThat(failure.getRetryAfter()).isEqualTo("120");
        assertThat(failure.getMessage()).isEqualTo("Rate limited.");
    }

    @Test
    @DisplayName("blank Retry-After is stored as null")
    void constructorWithRetryAfter_blankValue_storesNull() {
        // GIVEN / WHEN
        GitInstallationVerificationException failure = new GitInstallationVerificationException(
                HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable", "Unavailable.", true, "  ");

        // THEN
        assertThat(failure.getRetryAfter()).isNull();
    }

    @Test
    @DisplayName("null Retry-After is stored as null")
    void constructorWithRetryAfter_nullValue_storesNull() {
        // GIVEN / WHEN
        GitInstallationVerificationException failure = new GitInstallationVerificationException(
                HttpStatus.BAD_GATEWAY, "github_installation_response_invalid", "Invalid.", true, null);

        // THEN
        assertThat(failure.getRetryAfter()).isNull();
    }
}
