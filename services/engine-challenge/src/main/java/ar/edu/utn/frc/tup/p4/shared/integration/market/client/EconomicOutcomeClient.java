package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingEconomicOutcomeResponse;
import java.util.Optional;
import java.util.UUID;

/** Reads the authoritative per-attempt economic outcome snapshot from Accounting. */
@SuppressWarnings("PMD.CommentSize")
public interface EconomicOutcomeClient {

    /**
     * Fetches the per-attempt economic outcome snapshot from Accounting when available.
     *
     * @param organizationId tenant organization identifier, or null when unknown
     * @param courseId course context
     * @param studentId student identifier
     * @param attemptId attempt identifier
     * @return current Accounting economic outcome snapshot, or empty when unavailable or not found
     */
    Optional<AccountingEconomicOutcomeResponse> fetchEconomicOutcome(
            UUID organizationId, UUID courseId, UUID studentId, UUID attemptId);
}
