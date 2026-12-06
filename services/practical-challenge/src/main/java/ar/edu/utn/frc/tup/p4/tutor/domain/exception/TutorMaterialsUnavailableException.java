package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

import lombok.Getter;

/** The provider answered the material listing with a status to relay. */
@Getter
public class TutorMaterialsUnavailableException extends RuntimeException {
    /** Serial version. */
    private static final long serialVersionUID = 1L;
    /** What the provider said about the listing. */
    private final Reason reason;

    /** Provider answers that map to a public status. */
    public enum Reason {
        /** The provider does not know the cohort, learner or section. */
        NOT_FOUND,
        /** The provider refuses the learner. */
        FORBIDDEN,
        /** The provider is temporarily out of service. */
        UNAVAILABLE
    }

    /**
     * Creates the exception with a safe message and the provider cause.
     * @param failureReason the classified provider answer
     * @param message safe public detail
     * @param cause the provider failure, kept out of every response
     */
    public TutorMaterialsUnavailableException(Reason failureReason, String message, Throwable cause) {
        super(message, cause);
        this.reason = failureReason;
    }
}
