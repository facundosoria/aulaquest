package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import java.util.UUID;

/**
 * Decides whether the independent review must run for one correction.
 *
 * <p>It exists so the reviewer can be sampled: during calibration every correction is
 * reviewed, afterwards only a deterministic sample. The deterministic guard always runs
 * regardless of this decision.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ReviewDecisionPort {

    /**
     * Tells whether this correction needs the semantic reviewer.
     * @param rubricVersionId pinned rubric version
     * @param inferenceId stable inference identity
     * @return whether the review must run
     */
    boolean requiresReview(UUID rubricVersionId, UUID inferenceId);
}
