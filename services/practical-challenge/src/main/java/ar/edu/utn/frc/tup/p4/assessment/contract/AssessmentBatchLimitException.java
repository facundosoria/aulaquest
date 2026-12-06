package ar.edu.utn.frc.tup.p4.assessment.contract;

/** A batch or payload exceeds a configured CON-204 limit. */
public class AssessmentBatchLimitException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a payload/batch size failure.
     *
     * @param message stable detail without evidence contents
     */
    public AssessmentBatchLimitException(String message) {
        super(message);
    }
}
