package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Translates theoretical Gateway responses without
 * exposing nested transport records. */
@Component
@RequiredArgsConstructor
public final class GatewayTheoreticalAttemptFactReader implements TheoreticalAttemptFactReader {
    /** Existing theoretical service transport. */
    private final GatewayTheoreticalChallengeClient client;
    /** Persisted attempt context used to scope authoritative remote reads. */
    private final AttemptRepository attempts;

    @Override
    public Optional<Instant> findSubmission(UUID attemptId) {
        return findSubmission(attemptId, organizationId(attemptId));
    }

    @Override
    public Optional<Instant> findSubmission(UUID attemptId, UUID organizationId) {
        return client.findSubmission(attemptId, organizationId);
    }

    @Override
    public boolean isAttemptMissing(UUID attemptId) {
        return client.isAttemptMissing(attemptId, organizationId(attemptId));
    }

    @Override
    public boolean isAwaitingManualCorrection(UUID attemptId) {
        // A 404 or a provider that predates the field is not a manual wait.
        return client.findFinalization(attemptId, organizationId(attemptId))
                .map(TheoreticalAttemptFinalizedResponse::awaitsManualCorrection)
                .orElse(false);
    }

    @Override
    public Optional<CorrectionFact> findCorrection(UUID attemptId) {
        return findCorrection(attemptId, organizationId(attemptId));
    }

    @Override
    public Optional<CorrectionFact> findCorrection(UUID attemptId, UUID organizationId) {
        return client.findCorrection(attemptId, organizationId)
                // No revision: provider predates rectifications.
                .map(response -> new CorrectionFact(response.status(), response.quality(), null,
                        response.gradeRevision() == null ? 1 : response.gradeRevision()));
    }

    private UUID organizationId(UUID attemptId) {
        return attempts.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId))
                .getOrganizationId();
    }
}
