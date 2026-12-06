package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Exception thrown when a call to LLM credit market fails.
 */
public class LlmCreditMarketException extends RuntimeException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Contract error code string (e.g. {@code capacity_pool_closed}).
     */
    private final String code;

    /**
     * HTTP status code returned by the server, or {@code null}.
     */
    private final Integer httpStatus;

    /**
     * Whether the failure is retryable according to contract §8.
     */
    private final boolean retryable;

    /**
     * Whether the outcome of the requested operation is unknown.
     */
    private final boolean outcomeUnknown;

    /**
     * Correlating request ID returned in problem detail, if present.
     */
    private final String requestId;

    /**
     * Constructs a full exception instance.
     *
     * @param message descriptive explanation of failure
     * @param errorCode contract error code
     * @param status HTTP status code, if any
     * @param isRetryable whether the call can be retried
     * @param isOutcomeUnknown whether the outcome of the call is indeterminate
     * @param reqId correlation request ID from problem detail
     * @param cause underlying cause
     */
    public LlmCreditMarketException(String message, String errorCode, Integer status,
                                    boolean isRetryable, boolean isOutcomeUnknown,
                                    String reqId, Throwable cause) {
        super(message, cause);
        this.code = errorCode;
        this.httpStatus = status;
        this.retryable = isRetryable;
        this.outcomeUnknown = isOutcomeUnknown;
        this.requestId = reqId;
    }

    /**
     * Constructs an exception instance without cause or request ID.
     *
     * @param message descriptive explanation of failure
     * @param errorCode contract error code
     * @param status HTTP status code, if any
     * @param isRetryable whether the call can be retried
     * @param isOutcomeUnknown whether the outcome of the call is indeterminate
     */
    public LlmCreditMarketException(String message, String errorCode, Integer status,
                                    boolean isRetryable, boolean isOutcomeUnknown) {
        this(message, errorCode, status, isRetryable, isOutcomeUnknown, null, null);
    }

    /**
     * Returns the contract error code.
     *
     * @return error code string
     */
    public String getCode() {
        return code;
    }

    /**
     * Returns the HTTP status code.
     *
     * @return HTTP status code, or {@code null} if no HTTP response was received
     */
    public Integer getHttpStatus() {
        return httpStatus;
    }

    /**
     * Returns whether the operation is retryable.
     *
     * @return {@code true} if retryable
     */
    public boolean isRetryable() {
        return retryable;
    }

    /**
     * Returns whether the outcome of the operation is unknown.
     *
     * @return {@code true} if outcome is unknown
     */
    public boolean isOutcomeUnknown() {
        return outcomeUnknown;
    }

    /**
     * Returns the correlation request ID from problem detail.
     *
     * @return request ID string, or {@code null}
     */
    public String getRequestId() {
        return requestId;
    }
}
