package ar.edu.utn.frc.tup.p4.clients;

import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

/**
 * Stable failure of the GitHub App installation verification seam. The status,
 * code, safe detail and retryability let the cohort flow distinguish a terminal
 * rejection from a transient failure without parsing upstream bodies.
 * Constructor Javadocs list every @param tag that Checkstyle requires.
 */
@SuppressWarnings("PMD.CommentSize")
public class GitHubAppInstallationVerificationException extends RuntimeException {

    /** Serialization version of this exception. */
    private static final long serialVersionUID = 1L;

    /** Suggested response status for this failure. */
    private final HttpStatus status;

    /** Stable machine-readable code. */
    private final String code;

    /** Safe detail that never contains raw upstream data. */
    private final String detail;

    /** Whether the same id may be retried safely. */
    private final boolean retryable;

    /** Optional Retry-After header value, preserved verbatim when present. */
    private final String retryAfter;

    /**
     * Creates a failure without Retry-After.
     *
     * @param paramStatus suggested response status
     * @param paramCode stable machine-readable code
     * @param paramDetail safe detail
     * @param paramRetryable whether the same id may be retried
     */
    public GitHubAppInstallationVerificationException(HttpStatus paramStatus, String paramCode,
            String paramDetail, boolean paramRetryable) {
        this(paramStatus, paramCode, paramDetail, paramRetryable, null, null);
    }

    /** Creates a failure with an optional Retry-After value.
     * @param paramStatus suggested response status
     * @param paramCode stable machine-readable code
     * @param paramDetail safe detail
     * @param paramRetryable whether the same id may be retried
     * @param paramRetryAfter Retry-After header value, or {@code null} */
    public GitHubAppInstallationVerificationException(HttpStatus paramStatus, String paramCode,
            String paramDetail, boolean paramRetryable, String paramRetryAfter) {
        this(paramStatus, paramCode, paramDetail, paramRetryable, paramRetryAfter, null);
    }

    /** Creates a failure preserving the internal cause for diagnostics.
     * @param paramStatus suggested response status
     * @param paramCode stable machine-readable code
     * @param paramDetail safe detail
     * @param paramRetryable whether the same id may be retried
     * @param paramRetryAfter Retry-After header value, or {@code null}
     * @param paramCause internal cause, never exposed to callers */
    GitHubAppInstallationVerificationException(HttpStatus paramStatus, String paramCode,
            String paramDetail, boolean paramRetryable, String paramRetryAfter, Throwable paramCause) {
        super(paramDetail, paramCause);
        this.status = paramStatus;
        this.code = paramCode;
        this.detail = paramDetail;
        this.retryable = paramRetryable;
        this.retryAfter = normalizeRetryAfter(paramRetryAfter);
    }

    private static String normalizeRetryAfter(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * Gets the suggested response status.
     *
     * @return suggested response status
     */
    public HttpStatus getStatus() {
        return status;
    }

    /**
     * Gets the stable machine-readable code.
     *
     * @return stable code
     */
    public String getCode() {
        return code;
    }

    /**
     * Reports whether the same installation id may be retried.
     *
     * @return {@code true} for transient or configuration failures
     */
    public boolean isRetryable() {
        return retryable;
    }

    /**
     * Gets the safe Retry-After value.
     *
     * @return Retry-After header value, or {@code null} when absent
     */
    public String getRetryAfter() {
        return retryAfter;
    }

    /**
     * Gets the safe detail, never the raw upstream response.
     *
     * @return safe detail
     */
    @Override
    public String getMessage() {
        return detail;
    }
}
