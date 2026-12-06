package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/** A remote result may exist and must be recovered with the original key. */
public class TutorResultUncertainException extends TutorServiceUnavailableException {
    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates a safe signal without exposing remote diagnostics.
     * @param cause the underlying transport failure
     */
    public TutorResultUncertainException(Throwable cause) {
        super("The LLM tutor call failed", cause);
    }
}
