package ar.edu.utn.frc.tup.p4.exceptions;

/** A library profile is still selected by a challenge and cannot be retired yet. */
public class EvaluationProfileInUseException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the actionable explanation. */
    public EvaluationProfileInUseException() {
        super("The evaluation profile is selected by a challenge; select another rubric there first");
    }
}
