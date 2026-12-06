package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

/**
 * Supplies the trusted execution facts of a finished submission run.
 *
 * <p>The counts come from the stored sandbox result, never from model text, source size
 * or a recomputation. When the trusted result is unavailable the implementation must
 * fail closed instead of returning zeroes: an infrastructure anomaly must never become
 * a student zero.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GradingExecutionEvidenceReader {

    /**
     * Reads aggregate facts of the exact finished SUBMIT run of an attempt.
     * @param attemptId attempt that owns the run
     * @return aggregate facts bound to the stored sandbox execution
     */
    GradingInferenceRequest.ExecutionEvidence read(String attemptId);
}
