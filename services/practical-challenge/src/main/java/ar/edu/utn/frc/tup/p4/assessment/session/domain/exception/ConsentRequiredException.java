package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the exchange has no consent or an unacceptable one (SES-004).
 * The message is for the student, in plain Spanish; the {@link Reason} is for the client.
 */
@SuppressWarnings("PMD.CommentSize")
public class ConsentRequiredException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Why the consent was refused, or null when unknown. */
    private final Reason reason;

    /**
     * Creates the exception without a machine-readable reason.
     * @param detail what is wrong, in plain Spanish, without the values sent
     */
    public ConsentRequiredException(String detail) {
        this(null, detail);
    }

    /**
     * Creates the exception.
     * @param why the machine-readable reason
     * @param detail what is wrong, in plain Spanish, without the values sent
     */
    public ConsentRequiredException(Reason why, String detail) {
        super(detail);
        this.reason = why;
    }

    /**
     * Gives the reason the consent was refused.
     * @return the reason, or {@code null} when none was set
     */
    public Reason getReason() {
        return reason;
    }

    /** Why a consent is refused. */
    public enum Reason {
        /** No consent was sent. */
        MISSING,
        /** The version is not in the catalog. */
        VERSION_INVALID,
        /** The accepted text does not match the version. */
        TEXT_MISMATCH,
        /** The acceptance date is missing. */
        DATE_MISSING,
        /** The acceptance date is later than the current time. */
        DATE_IN_FUTURE
    }
}
