package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Tema 05 publication freeze request. Idempotent by {@code operationId}.
 *
 * @param challengeId challenge being published
 * @param operationId idempotency key, stable across retries
 * @param draftRevision opaque Motor digest of the draft, never interpreted by Tema 05
 * @param requestedBy professor whose canonical refs Tema 05 reads
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalPublicationFreezeRequest(
        @JsonProperty("challenge_id")
        UUID challengeId,

        @JsonProperty("operation_id")
        UUID operationId,

        @JsonProperty("draft_revision")
        String draftRevision,

        @JsonProperty("requested_by")
        UUID requestedBy) {
}
