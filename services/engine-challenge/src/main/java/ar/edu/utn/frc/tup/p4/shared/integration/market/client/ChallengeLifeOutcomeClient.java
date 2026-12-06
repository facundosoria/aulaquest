package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLifeOutcomeResponse;
import java.util.Optional;
import java.util.UUID;

/** Reads the authoritative per-attempt life outcome snapshot from Accounting for reconciliation. */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeLifeOutcomeClient {

    /**
     * Fetches the per-attempt life outcome snapshot from Accounting when available.
     *
     * @param organizationId tenant organization identifier
     * @param courseId course context
     * @param studentId student identifier
     * @param attemptId attempt identifier
     * @return current Accounting life outcome snapshot, or empty when unavailable or not found
     */
    Optional<AccountingLifeOutcomeResponse> fetchLifeOutcome(
            UUID organizationId, UUID courseId, UUID studentId, UUID attemptId);
}
