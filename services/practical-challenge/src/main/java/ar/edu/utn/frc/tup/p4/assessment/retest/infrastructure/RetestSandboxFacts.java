package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest.ExecutionEvidence;
import ar.edu.utn.frc.tup.p4.services.RetestExecutionFacts;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Gives the grading plan the aggregate facts a re-correction recorded, which a retest run shows the AI evaluator in
 * place of the facts stored for the original submission.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class RetestSandboxFacts implements RetestExecutionFacts {

    /** Persistence of the recorded facts. */
    private final RetestRepository retests;

    /**
     * Creates the provider.
     * @param retestRepository persistence of the recorded facts
     */
    public RetestSandboxFacts(RetestRepository retestRepository) {
        this.retests = retestRepository;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<ExecutionEvidence> forRegrade(UUID regradeId) {
        return retests.findSandboxFacts(regradeId).map(recorded -> {
            var facts = recorded.facts();
            return new ExecutionEvidence(recorded.sandboxExecutionId(), facts.total(), facts.total(), facts.passed(),
                    facts.timedOut());
        });
    }
}
