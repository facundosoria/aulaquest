package ar.edu.utn.frc.tup.p4.clients;

import org.springframework.http.HttpStatus;

/**
 * Controlled failure of the GitHub App installation protocol seam. The reason
 * is stable so the cohort flow can map it without parsing the message.
 */
public class GitHubAppInstallationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Stable reasons of the protocol seam and the status each one suggests.
     */
    public enum Reason {

        /** The App slug is blank, so no authorization URL can be built. */
        NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE,
                "The GitHub App is not configured for this environment"),

        /** The caller did not provide the single-use state. */
        INVALID_STATE(HttpStatus.BAD_REQUEST, "The installation state is required"),

        /** The callback installation id is not a positive GitHub installation id. */
        INVALID_INSTALLATION_ID(HttpStatus.BAD_REQUEST, "installation_id must be a positive number");

        /** Suggested HTTP status of the reason. */
        private final HttpStatus status;

        /** Safe message that never contains provider input. */
        private final String message;

        Reason(HttpStatus paramStatus, String paramMessage) {
            this.status = paramStatus;
            this.message = paramMessage;
        }

        /**
         * Gets the suggested HTTP status.
         *
         * @return suggested status
         */
        public HttpStatus getStatus() {
            return status;
        }

        /**
         * Gets the safe message, which never contains provider input.
         *
         * @return safe message
         */
        public String getMessage() {
            return message;
        }
    }

    /** Stable reason of the failure. */
    private final Reason reason;

    /**
     * Creates the exception from a stable reason.
     *
     * @param paramReason protocol reason
     */
    public GitHubAppInstallationException(Reason paramReason) {
        super(paramReason.getMessage());
        this.reason = paramReason;
    }

    /**
     * Gets the stable reason.
     *
     * @return protocol reason
     */
    public Reason getReason() {
        return reason;
    }

    /**
     * Gets the suggested HTTP status of the reason.
     *
     * @return suggested status
     */
    public HttpStatus getStatus() {
        return reason.getStatus();
    }
}
