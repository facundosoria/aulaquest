package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;

import java.util.Optional;
import java.util.UUID;

/**
 * Supplies the aggregate sandbox facts of a re-correction, which a retest run shows the AI evaluator instead of the
 * ones stored for the original submission. The grading plan side only knows this port; the retest module
 * implements it from what it recorded while the sandbox answer was at hand.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RetestExecutionFacts {

    /**
     * Reads the facts of a finished re-correction.
     * @param regradeId the re-correction
     * @return the facts, empty when the run did not record them or they are inconsistent
     */
    Optional<GradingInferenceRequest.ExecutionEvidence> forRegrade(UUID regradeId);
}
