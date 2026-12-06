package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Reviews outside locks, then accepts privately under original coordinator ownership. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanLlmAcceptanceService {
    /** Stable private accepted components; replay never changes their text or identity. */
    private final GradingPlanLlmResultJpaRepository results;
    /** Scalar original operation check, before private payload/review access. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Same required independent safety as legacy, not a permissive fallback. */
    private final GradingFeedbackPreparationService preparation;
    /** Atomic revalidation, measurement and next-tier scheduling. */
    private final GradingPlanRunService coordinator;
    /** Shared operational clock. */
    private final Clock clock;

    /**
     * Accepts one safe original component without publishing any academic subtotal.
     * @param operation original persisted plan inference identity
     * @return true for accepted/replayed content; false when teacher authority won
     */
    @Transactional(propagation = Propagation.NEVER)
    public boolean accept(UUID operation) {
        if (!inferences.existsByIdAndPlanOperationId(operation, operation)) {
            throw new GradingPlanConflictException("Only an original plan operation can accept a private LLM result");
        }
        if (results.existsById(operation)) {
            return true;
        }
        var eligible = coordinator.prepareLlmReview(operation);
        if (eligible.isEmpty()) {
            return results.existsById(operation);
        }
        var reviewed = preparation.prepare(eligible.orElseThrow());
        return coordinator.completeLlm(operation, reviewed, clock.instant());
    }

    /**
     * Ends one outstanding original component that can no longer be accepted, sending its run to a
     * teacher instead of leaving the item waiting for an answer that will never arrive.
     * @param operation original persisted plan inference identity
     * @param reason bounded review cause
     * @return true when the run now requires review
     */
    @Transactional(propagation = Propagation.NEVER)
    public boolean reject(UUID operation, GradingPlanRunService.ReviewReason reason) {
        return coordinator.rejectLlm(operation, reason);
    }

    /**
     * Parks an outstanding original component that could not be graded in time: the run goes on and publishes a
     * provisional grade without it, while the component is sent again in the background.
     * @param operation original persisted plan inference identity
     * @param next instant of the next background retry
     * @return true when the component now waits in the background
     */
    @Transactional(propagation = Propagation.NEVER)
    public boolean awaitAi(UUID operation, Instant next) {
        return coordinator.awaitAi(operation, next);
    }
}
