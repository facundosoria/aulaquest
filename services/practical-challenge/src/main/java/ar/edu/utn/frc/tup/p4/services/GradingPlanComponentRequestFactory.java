package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInputTooLargeException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Prepares the trusted input of one claimed language model criterion of a canonical plan.
 *
 * <p>It never reads current authoring content: the attempt identity comes from the frozen run, the
 * prompt owner from the immutable projection of that plan version, and every other fact from the
 * same frozen-delivery loader the legacy path uses. Missing provenance fails closed, so the caller
 * parks the run for the teacher instead of inventing an operation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanComponentRequestFactory {

    /** Original run identity, read outside the reservation transaction. */
    private final GradingPlanRunJpaRepository runs;
    /** Immutable criterion-to-prompt ownership of the pinned plan. */
    private final GradingPlanLlmProjectionJpaRepository projections;
    /** Exact stored rubric content of the approved projection. */
    private final LlmGradingVersionService rubrics;
    /** Frozen requirements, bounded sources and stored sandbox facts. */
    private final GradingInputLoader inputs;
    /** Sandbox facts of the re-correction a retest run is scored against, when the retest module is present. */
    private final ObjectProvider<RetestExecutionFacts> retestFacts;

    /**
     * Builds the input of one claimed item operation.
     * @param claim current original item claim
     * @return the prepared input, or empty when its frozen provenance is unavailable
     * @throws GradingInputTooLargeException when the prompt of the item exceeds the configured maximum
     */
    public Optional<GradingInferenceRequest> prepare(GradingPlanRunService.Claim claim) {
        String attemptId = runs.findAttemptIdentity(claim.runId()).orElse(null);
        var binding = projections.findByPlanVersionIdAndItemId(claim.planVersionId(), claim.itemId()).orElse(null);
        if (attemptId == null || binding == null) {
            return Optional.empty();
        }
        try {
            var rubric = rubrics.find(binding.getLlmGradingVersionId());
            var regrade = runs.findRetestRegradeId(claim.runId());
            if (regrade.isEmpty()) {
                return Optional.of(inputs.loadForItem(attemptId, claim.operationId(), rubric));
            }
            var facts = retestFacts.getIfAvailable();
            var evidence = facts == null ? Optional.<GradingInferenceRequest.ExecutionEvidence>empty()
                    : facts.forRegrade(regrade.orElseThrow());
            return evidence.isEmpty() ? Optional.empty() : Optional.of(inputs.loadForRetestItem(attemptId,
                    claim.operationId(), rubric, evidence.orElseThrow()));
        } catch (GradingInputTooLargeException tooLarge) {
            // Deterministic over the frozen delivery: the caller names it instead of reporting a missing adapter.
            log.warn("GRADING_PLAN_COMPONENT_INPUT_TOO_LARGE runId={} itemId={} promptChars={} maxPromptChars={}",
                    claim.runId(), claim.itemId(), tooLarge.getPromptChars(), tooLarge.getMaxPromptChars());
            throw tooLarge;
        } catch (RuntimeException unavailable) {
            log.warn("GRADING_PLAN_COMPONENT_INPUT_UNAVAILABLE runId={} itemId={} ({})", claim.runId(),
                    claim.itemId(), unavailable.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
