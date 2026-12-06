package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

/**
 * Refusals of the Git proxy (GIT-007, GIT-015, GIT-022). Each carries an HTTP
 * status and a CON-600 slug. Ordinary ref updates are only observed; the
 * deadline upload can write only its reserved ref and commit.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public enum GitProxyFailure {

    /** No Basic credential, answered with the Basic challenge (CON-207). */
    AUTHENTICATION_REQUIRED(401, "authentication-required",
            PracticalErrorCode.UNAUTHENTICATED),

    /** The token is missing, unknown or malformed. */
    SESSION_TOKEN_INVALID(401, "session-token-invalid",
            PracticalErrorCode.PRACTICAL_SESSION_TOKEN_INVALID),

    /** The session was revoked. */
    SESSION_REVOKED(401, "session-revoked",
            PracticalErrorCode.PRACTICAL_SESSION_REVOKED),

    /** The token lifetime elapsed. */
    SESSION_EXPIRED(401, "session-expired",
            PracticalErrorCode.PRACTICAL_SESSION_EXPIRED),

    /** The device proof is unknown, expired, replayed or signed by another key (CON-209). */
    DEVICE_PROOF_INVALID(401, "device-proof-invalid",
            PracticalErrorCode.PRACTICAL_DEVICE_PROOF_INVALID),

    /** The session or deadline reservation does not authorize the request. */
    ACCESS_DENIED(403, "access-denied",
            PracticalErrorCode.FORBIDDEN),

    /** The session is no longer active. */
    SESSION_NOT_ACTIVE(409, "session-not-active",
            PracticalErrorCode.PRACTICAL_SESSION_NOT_ACTIVE),

    /** The attempt is no longer in progress or was frozen. */
    ATTEMPT_NOT_ACTIVE(409, "attempt-not-active",
            PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_ACTIVE),

    /** The challenge template is not eligible for the environment. */
    ENVIRONMENT_NOT_ELIGIBLE(409, "environment-not-eligible",
            PracticalErrorCode.PRACTICAL_ENVIRONMENT_NOT_ELIGIBLE),

    /** The path or query is not one of the exact Smart HTTP endpoints. */
    PATH_NOT_FOUND(404, "not-found",
            PracticalErrorCode.ROUTE_NOT_FOUND),

    /** A malformed request the proxy cannot serve. */
    BAD_REQUEST(400, "bad-request",
            PracticalErrorCode.BAD_REQUEST),

    /** The pack exceeds the configured maximum (GIT-016). */
    PACK_TOO_LARGE(413, "pack-too-large",
            PracticalErrorCode.PRACTICAL_GIT_PACK_TOO_LARGE),

    /** The environment is off for new attempts, retryable (GIT-017). */
    ASSESSMENT_DISABLED(503, "assessment-disabled",
            PracticalErrorCode.PRACTICAL_ASSESSMENT_DISABLED),

    /**
     * No durable evidence backend (EVS-010): the proxy refuses before any upstream
     * request so an accepted push cannot be dropped. Reuses the retryable CON-600
     * {@code assessment-disabled} slug, because the route is temporarily unable to
     * serve safely and a client must keep its token and retry later.
     */
    EVIDENCE_BACKEND_UNAVAILABLE(503, "assessment-disabled",
            PracticalErrorCode.PRACTICAL_EVIDENCE_BACKEND_UNAVAILABLE),

    /** Upstream may have accepted a Git operation but the durable receipt could not be confirmed. */
    EVIDENCE_INDETERMINATE(503, "evidence-indeterminate",
            PracticalErrorCode.PRACTICAL_EVIDENCE_INDETERMINATE),

    /**
     * The student workspace is still being prepared in the background (C3):
     * retryable, answered with the contract's {@code Retry-After} hint.
     */
    WORKSPACE_PROVISIONING(503, "workspace-provisioning",
            PracticalErrorCode.PRACTICAL_WORKSPACE_PROVISIONING, RetryHints.WORKSPACE_PROVISIONING_SECONDS),

    /**
     * The student workspace could not be prepared (C3): the student retries the
     * attempt from the web, so this refusal is not retryable from the desktop.
     */
    WORKSPACE_FAILED(409, "workspace-failed",
            PracticalErrorCode.PRACTICAL_WORKSPACE_FAILED),

    /** The upstream repository or credential is not configured yet. */
    NOT_CONFIGURED(503, "assessment-not-configured",
            PracticalErrorCode.PRACTICAL_ASSESSMENT_NOT_CONFIGURED),

    /** The upstream Git provider failed or refused the request (never leaks its body). */
    UPSTREAM_ERROR(502, "upstream-error",
            PracticalErrorCode.BAD_GATEWAY);

    /** HTTP status of the answer. */
    private final int httpStatus;

    /** CON-600 slug of the answer. */
    private final String slug;

    /** Stable machine-readable code of the answer. */
    private final PracticalErrorCode errorCode;

    /** Seconds of the {@code Retry-After} header, 0 when the refusal carries none. */
    private final int retryAfterSeconds;

    GitProxyFailure(int status, String errorSlug, PracticalErrorCode stableCode) {
        this(status, errorSlug, stableCode, 0);
    }

    GitProxyFailure(int status, String errorSlug, PracticalErrorCode stableCode, int retryAfter) {
        this.httpStatus = status;
        this.slug = errorSlug;
        this.errorCode = stableCode;
        this.retryAfterSeconds = retryAfter;
    }

    /**
     * Gives the HTTP status of the answer.
     * @return the status
     */
    public int httpStatus() {
        return httpStatus;
    }

    /**
     * Gives the CON-600 slug of the answer.
     * @return the slug
     */
    public String slug() {
        return slug;
    }

    /**
     * Gives the stable machine-readable code of the answer.
     * @return the code
     */
    public PracticalErrorCode code() {
        return errorCode;
    }

    /**
     * Gives the seconds of the {@code Retry-After} hint.
     * @return the seconds, or 0 when the refusal carries none
     */
    public int retryAfterSeconds() {
        return retryAfterSeconds;
    }

    /** Seconds the shared contract fixes for the retry hint of a workspace being prepared (C3). */
    private static final class RetryHints {

        /** The contract's {@code Retry-After} for {@code workspace-provisioning}. */
        private static final int WORKSPACE_PROVISIONING_SECONDS = 3;
    }
}
