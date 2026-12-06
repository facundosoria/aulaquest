package ar.edu.utn.frc.tup.p4.exceptions;

/** The profile is not in the caller library; others look the same. */
public class EvaluationProfileNotFoundException extends RuntimeException {

    /** Serialization version of the exception. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception without revealing foreign profiles. */
    public EvaluationProfileNotFoundException() {
        super("Evaluation profile not found");
    }
}
