package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException.Reason;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The frozen verification reasons behind the GitHub App installation check. */
class GitHubInstallationVerificationExceptionTest {

    private static final int HTTP_BAD_REQUEST = 400;

    private static final int HTTP_NOT_FOUND = 404;

    private static final int HTTP_UNPROCESSABLE_ENTITY = 422;

    private static final int HTTP_BAD_GATEWAY = 502;

    private static final int HTTP_SERVICE_UNAVAILABLE = 503;

    @Test
    void mapsEveryReasonToItsFrozenStatusAndWireCode() {
        assertReason(Reason.INSTALLATION_ID_INVALID, HTTP_BAD_REQUEST, "installation_id_invalid");
        assertReason(Reason.INSTALLATION_NOT_FOUND_FOR_APP, HTTP_NOT_FOUND, "installation_not_found_for_app");
        assertReason(Reason.INSTALLATION_TARGET_NOT_ORGANIZATION, HTTP_UNPROCESSABLE_ENTITY,
                "installation_target_not_organization");
        assertReason(Reason.GITHUB_INSTALLATION_RESPONSE_INVALID, HTTP_BAD_GATEWAY,
                "github_installation_response_invalid");
        assertReason(Reason.GITHUB_APP_AUTHENTICATION_FAILED, HTTP_SERVICE_UNAVAILABLE,
                "github_app_authentication_failed");
        assertReason(Reason.GITHUB_RATE_LIMITED, HTTP_SERVICE_UNAVAILABLE, "github_rate_limited");
        assertReason(Reason.GITHUB_UNAVAILABLE, HTTP_SERVICE_UNAVAILABLE, "github_unavailable");
    }

    @Test
    void keepsTheRetryAfterHintOptionalAndRaw() {
        GitHubInstallationVerificationException withoutHint =
                new GitHubInstallationVerificationException(Reason.GITHUB_RATE_LIMITED);
        GitHubInstallationVerificationException withHint =
                new GitHubInstallationVerificationException(Reason.GITHUB_RATE_LIMITED, "42");

        assertThat(withoutHint.reason()).isEqualTo(Reason.GITHUB_RATE_LIMITED);
        assertThat(withoutHint.retryAfter()).isNull();
        assertThat(withHint.reason()).isEqualTo(Reason.GITHUB_RATE_LIMITED);
        assertThat(withHint.retryAfter()).isEqualTo("42");
        assertThat(withHint.getMessage()).isEqualTo(Reason.GITHUB_RATE_LIMITED.detail());
    }

    private void assertReason(Reason reason, int status, String code) {
        assertThat(reason.status()).isEqualTo(status);
        assertThat(reason.code()).isEqualTo(code);
        assertThat(reason.code()).isEqualTo(reason.code().toLowerCase());
        assertThat(reason.detail()).isNotBlank();
        assertThat(reason.detail()).doesNotContain(reason.code());
        assertThat(new GitHubInstallationVerificationException(reason).getMessage()).isEqualTo(reason.detail());
    }
}
