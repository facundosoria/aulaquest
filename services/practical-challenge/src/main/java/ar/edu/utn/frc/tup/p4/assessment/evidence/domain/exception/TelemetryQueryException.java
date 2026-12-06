package ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception;

/**
 * Controlled telemetry failures; never include database or payload text.
 */
public class TelemetryQueryException extends RuntimeException {
    /** Serialization identity. */
    private static final long serialVersionUID = 1L;
    /** Stable classification. */
    private final Code failureCode;

    /** Creates a safe query failure.
     * @param failure stable safe classification
     */
    public TelemetryQueryException(Code failure) {
        super(failure.name());
        this.failureCode = failure;
    }

    /** Preserves internal diagnostics without exposing their text in the wire problem.
     * @param failure stable safe classification
     * @param cause internal cause, never serialized
     */
    public TelemetryQueryException(Code failure, Throwable cause) {
        super(failure.name(), cause);
        this.failureCode = failure;
    }

    /** Exposes only the safe classification.
     * @return the safe classification
     */
    public Code code() {
        return failureCode;
    }

    /** Failures of query validation, admission and bounded projection. */
    public enum Code {
        /** Unpaired, malformed, reversed or oversized UTC range. */
        INVALID_RANGE,
        /** Unsupported bucket or too many fixed grid buckets. */
        INVALID_BUCKET,
        /** Explicit source or response budget overflow. */
        BUDGET_EXCEEDED,
        /** Per-actor or per-instance admission is exhausted. */
        BUSY,
        /** A bounded local source read failed. */
        UNAVAILABLE
    }
}
