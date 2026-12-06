package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.services.LlmGradingRecoveryService;

/**
 * Handles one claimed recovery action.
 *
 * <p>Implementations must complete the claim through
 * {@link LlmGradingRecoveryService#complete}. They must respect the scheduled action:
 * {@code RETRY_DISPATCH} may only be retried after current eligibility and budget checks,
 * and {@code RECONCILE} may only look up the same operation, never re-dispatch it.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GradingRecoveryHandler {

    /**
     * Handles the action that the claim scheduled.
     * @param claim fenced ownership of the due action
     */
    void handle(LlmGradingRecoveryService.Claim claim);
}
