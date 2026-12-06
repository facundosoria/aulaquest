package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception;

/**
 * Raised when criterion or dimension grade adjustments are requested while the feature flag is disabled.
 */
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentCriteriaDisabledException extends RuntimeException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /** Creates the exception. */
    public GradeAdjustmentCriteriaDisabledException() {
        super("Criterion and dimension grade adjustments are currently disabled.");
    }
}
