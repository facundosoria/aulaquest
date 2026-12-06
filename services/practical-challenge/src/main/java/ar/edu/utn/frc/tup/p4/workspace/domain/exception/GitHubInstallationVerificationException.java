package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Failure of the GitHub App installation verification flow. Every instance
 * carries one frozen {@link Reason}, so the web layer maps it to the exact
 * agreed status, lowercase wire code and safe fixed detail without ever
 * exposing a provider response, the app JWT or the private key.
 */
public class GitHubInstallationVerificationException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Frozen reason of the failure.
     */
    private final Reason verificationReason;

    /**
     * Raw {@code Retry-After} hint as the provider sent it, or null.
     */
    private final String retryAfterHint;

    /**
     * Creates the exception without a retry hint.
     * @param reason the frozen reason of the failure
     */
    public GitHubInstallationVerificationException(Reason reason) {
        this(reason, null);
    }

    /**
     * Creates the exception with the raw provider retry hint. The web layer is
     * the only owner that validates and sanitizes it before emitting a header.
     * @param reason the frozen reason of the failure
     * @param retryAfter the raw {@code Retry-After} value, null when absent
     */
    public GitHubInstallationVerificationException(Reason reason, String retryAfter) {
        super(reason.detail());
        this.verificationReason = reason;
        this.retryAfterHint = retryAfter;
    }

    /**
     * Returns the frozen reason of the failure.
     * @return the reason, never null
     */
    public Reason reason() {
        return verificationReason;
    }

    /**
     * Returns the raw provider retry hint.
     * @return the raw {@code Retry-After} value, or null when absent
     */
    public String retryAfter() {
        return retryAfterHint;
    }

    /**
     * Frozen outcomes of the verification flow. Each one owns the safe fixed
     * English detail, the HTTP status and the exact lowercase wire code the
     * Courses contract expects. No member carries provider text.
     */
    public enum Reason {

        /** The path installation id is not a positive signed 64-bit decimal integer. */
        INSTALLATION_ID_INVALID(400, "installation_id_invalid",
                "The installation id must be a positive signed 64-bit decimal integer"),

        /** No installation of this App exists for the requested id. */
        INSTALLATION_NOT_FOUND_FOR_APP(404, "installation_not_found_for_app",
                "The GitHub App has no installation for the requested id"),

        /** The installation exists but targets a user account, not an organization. */
        INSTALLATION_TARGET_NOT_ORGANIZATION(422, "installation_target_not_organization",
                "The GitHub installation does not target an organization"),

        /** The provider payload is malformed or does not match the requested id. */
        GITHUB_INSTALLATION_RESPONSE_INVALID(502, "github_installation_response_invalid",
                "The GitHub installation response is invalid or does not match the requested id"),

        /** This service's GitHub App credentials were rejected by GitHub. */
        GITHUB_APP_AUTHENTICATION_FAILED(503, "github_app_authentication_failed",
                "The GitHub App credentials were rejected"),

        /** GitHub answered that the rate limit for this App was exceeded. */
        GITHUB_RATE_LIMITED(503, "github_rate_limited", "The GitHub API rate limit was exceeded"),

        /** GitHub could not be reached or answered with a server failure. */
        GITHUB_UNAVAILABLE(503, "github_unavailable", "The GitHub API is unavailable");

        /**
         * HTTP status of the failure.
         */
        private final int httpStatus;

        /**
         * Exact lowercase wire code of the failure.
         */
        private final String wireCode;

        /**
         * Safe fixed English detail of the failure.
         */
        private final String safeDetail;

        Reason(int status, String code, String detail) {
            this.httpStatus = status;
            this.wireCode = code;
            this.safeDetail = detail;
        }

        /**
         * Returns the HTTP status of the failure.
         * @return the status code
         */
        public int status() {
            return httpStatus;
        }

        /**
         * Returns the exact lowercase wire code of the failure.
         * @return the wire code
         */
        public String code() {
            return wireCode;
        }

        /**
         * Returns the safe fixed English detail of the failure.
         * @return the detail, never provider text
         */
        public String detail() {
            return safeDetail;
        }
    }
}
