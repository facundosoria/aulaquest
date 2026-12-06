package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import java.util.UUID;

/**
 * Port that is told when a re-correction leaves {@code PENDING} because its run finished. The evaluator calls
 * it once per closed row and never depends on what it does: a listener that fails must not turn a finished run
 * into an error.
 *
 * <p>It exists so a consumer of the re-corrections, such as a retest batch, can follow a run to its end without
 * the re-correction knowing about it.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RegradeCompletionListener {

    /**
     * Tells the listener that the row was just closed.
     * @param regradeId the re-correction that left {@code PENDING}
     */
    void completed(UUID regradeId);
}
