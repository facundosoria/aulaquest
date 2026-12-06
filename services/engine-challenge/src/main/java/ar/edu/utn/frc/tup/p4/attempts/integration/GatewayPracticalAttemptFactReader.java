package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptFinalizationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Translates practical Gateway responses into attempt-owned facts. */
@Component
@RequiredArgsConstructor
public final class GatewayPracticalAttemptFactReader implements PracticalAttemptFactReader {
    /** Practical submission transport. */
    private final GatewayPracticalAttemptFinalizationClient finalization;
    /** Practical correction transport. */
    private final GatewayPracticalCorrectionClient corrections;
    /** Persisted attempt context used to scope recovery reads. */
    private final AttemptRepository attempts;

    @Override
    public Instant submittedAt(UUID attemptId) {
        return submittedAt(attemptId, organizationId(attemptId));
    }

    @Override
    public Instant submittedAt(UUID attemptId, UUID organizationId) {
        return finalization.submittedAt(attemptId, organizationId);
    }

    @Override
    public Optional<Instant> findSubmission(UUID attemptId) {
        return findSubmission(attemptId, organizationId(attemptId));
    }

    @Override
    public Optional<Instant> findSubmission(UUID attemptId, UUID organizationId) {
        return finalization.findSubmission(attemptId, organizationId);
    }

    @Override
    public boolean isAttemptMissing(UUID attemptId) {
        return finalization.isAttemptMissing(attemptId, organizationId(attemptId));
    }

    @Override
    public Optional<CorrectionFact> findCorrection(UUID attemptId) {
        return findCorrection(attemptId, organizationId(attemptId));
    }

    @Override
    public Optional<CorrectionFact> findCorrection(UUID attemptId, UUID organizationId) {
        return corrections.find(attemptId, organizationId).map(response -> PracticalCorrectionFacts.readPlan(attemptId,
                response.gradingPlan(), new CorrectionFact(response.status(), response.quality(),
                        response.correctionId(), 1, response.minimumsMet())));
    }

    private UUID organizationId(UUID attemptId) {
        return attempts.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId))
                .getOrganizationId();
    }
}
