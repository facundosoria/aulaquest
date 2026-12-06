package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Cancels work that no longer matters once a teacher takes over.
 *
 * <p>It stops the local ledger first and then asks the peer to cancel an operation that was
 * not dispatched, so no cost is generated. Every remote failure is swallowed on purpose: the
 * teacher authority does not depend on the peer being reachable.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingCancellationService {

    /** Durable inference of the attempt. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Local cancellation and recovery cleanup. */
    private final LlmGradingInferenceStore store;
    /** Peer transport; absent until the endpoint exists. */
    private final ObjectProvider<LlmInferenceTransport> transport;
    /** Resolves the actual cohort; attempt identity is never a course identifier. */
    private final ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository attempts;

    /**
     * Cancels the pending inference of an attempt, if any.
     * @param attemptId attempt a teacher now owns
     */
    public void cancelForAttempt(String attemptId) {
        var operations = inferences.findAllByAttemptIdOrderById(attemptId).stream()
                .filter(row -> row.getState() != GradingInferenceState.CANCELLED && row.getState() != GradingInferenceState.COMPLETED)
                .map(ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity::getId).toList();
        if (operations.isEmpty()) {
            return;
        }
        // Stop every local operation before any remote call can delay teacher takeover.
        operations.forEach(store::cancel);
        String cohort = attempts.findById(attemptId).map(ar.edu.utn.frc.tup.p4.entities.AttemptEntity::getCourseCohortId)
                .orElse(null);
        var peer = transport.getIfAvailable();
        if (peer == null || cohort == null || cohort.isBlank()) {
            return;
        }
        operations.forEach(id -> {
            try {
                peer.cancel(cohort, id);
            } catch (RuntimeException unreachable) {
                // A teacher already owns the correction; the peer can be reconciled later.
                log.debug("Cancellation of {} was not accepted by the peer", id, unreachable);
            }
        });
    }
}
