package ar.edu.utn.frc.tup.p4.shared.error;

/** An INCOMPLETE challenge (no material linked) cannot be published. */
public class IncompleteChallengeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Practical content is not persisted in Tema 05 yet. */
    public static final String PRACTICAL_CONTENT_NOT_CONFIRMED = "PRACTICAL_CONTENT_NOT_CONFIRMED";

    /** Theoretical content is not confirmed by Tema 04 yet. */
    public static final String THEORETICAL_CONTENT_NOT_CONFIRMED = "THEORETICAL_CONTENT_NOT_CONFIRMED";

    /** No single freeze of the practical draft exists in Tema 05. */
    public static final String PRACTICAL_PUBLICATION_NOT_FROZEN = "PRACTICAL_PUBLICATION_NOT_FROZEN";

    /** The challenge has no academic material linked. */
    public static final String CHALLENGE_MATERIAL_MISSING = "CHALLENGE_MATERIAL_MISSING";

    /** Machine-readable reason of the refusal, or null when none is recorded. */
    private final String reason;

    /**
     * Creates the exception for an attempt to publish an incomplete challenge.
     *
     * @param message human-readable rejection detail
     */
    public IncompleteChallengeException(String message) {
        this(null, message);
    }

    /**
     * Creates the exception for an incomplete challenge with a reason.
     *
     * @param reasonCode stable reason, one of the constants of this class
     * @param message human-readable rejection detail
     */
    public IncompleteChallengeException(String reasonCode, String message) {
        super(message);
        this.reason = reasonCode;
    }

    /**
     * Returns the machine-readable reason of the refusal.
     *
     * @return stable reason, or null when none was recorded
     */
    public String getReason() {
        return reason;
    }
}
