package ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception;

/** Safe erasure failure categories; messages never include submitted content. */
public class EvidenceErasureException extends RuntimeException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Stable failure category. */
    private final Code failureCode;

    /**
     * Creates a content-free failure.
     * @param category the category
     */
    public EvidenceErasureException(Code category) {
        super(category.name());
        this.failureCode = category;
    }

    /**
     * Returns the safe category.
     * @return the category
     */
    public Code code() {
        return failureCode;
    }

    /** Erasure rejection categories. */
    public enum Code {
        /** Reason is missing or is not a controlled reason code. */
        INVALID_REASON,
        /** The payload already carries an erasure marker. */
        ALREADY_ERASED,
        /** The event is not a CON-008 content-bearing type. */
        NOT_ERASABLE,
        /** Audit was retained but clearing failed. */
        CLEARING_FAILED
    }
}
