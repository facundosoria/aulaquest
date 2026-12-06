package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/** Private reference failure with a safe internal diagnosis. */
public class TutorReferenceInvalidException extends TutorServerException {
    /** Serialization identity. */
    private static final long serialVersionUID = 1L;
    /** Internal diagnostic; never included in the public problem response. */
    private final Reason failureReason;

    /**
     * Creates a reference integrity failure.
     * @param diagnosticReason safe internal classification
     */
    public TutorReferenceInvalidException(Reason diagnosticReason) {
        super();
        this.failureReason = diagnosticReason;
    }

    /** @return safe operational diagnosis */
    public Reason reason() {
        return failureReason;
    }

    /** Internal diagnoses without submitted values or solution content. */
    public enum Reason {
        /** Bound revision was not found. */
        MISSING_REVISION,
        /** Bound revision belongs to another challenge. */
        CHALLENGE_MISMATCH,
        /** Confirmed template differs from the fixed attempt version. */
        TEMPLATE_MISMATCH,
        /** Confirmed statement differs from the fixed attempt fingerprint. */
        STATEMENT_MISMATCH,
        /** Private content is null or blank. */
        EMPTY_CONTENT
    }
}
