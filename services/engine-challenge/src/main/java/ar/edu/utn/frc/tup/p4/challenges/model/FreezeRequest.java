package ar.edu.utn.frc.tup.p4.challenges.model;

import java.util.UUID;

/**
 * Request to freeze a practical publication. Idempotent by {@code operationId}: a retry reuses it.
 * Nothing here is an agreed wire contract; an adapter translates it once the exchange is agreed.
 * The adapter refuses the freeze when {@code organizationId} or {@code requestedBy} is missing:
 * Tema 05 requires the organization query parameter and compares {@code requested_by} with the
 * delegated identity, so neither request can succeed without them.
 * @param challengeId challenge being published
 * @param operationId idempotency key, stable across retries
 * @param draftRevision Motor digest of the academic definition being frozen
 * @param requestedBy identity of the editor who asked for the publication
 * @param organizationId organization owning the challenge
 */
@SuppressWarnings("PMD.CommentSize")
public record FreezeRequest(UUID challengeId, UUID operationId, String draftRevision, UUID requestedBy,
        UUID organizationId) {
}
