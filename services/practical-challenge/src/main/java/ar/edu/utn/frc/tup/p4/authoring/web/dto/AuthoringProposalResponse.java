package ar.edu.utn.frc.tup.p4.authoring.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/* Reviewable proposal returned to the front; acceptance never writes Git. */
public record AuthoringProposalResponse(
        @JsonProperty("proposal_id") String proposalId,
        @JsonProperty("operation_id") String operationId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("status") String status,
        @JsonProperty("base_revision") String baseRevision,
        @JsonProperty("snapshot_sha256") String snapshotSha256,
        @JsonProperty("summary") String summary,
        @JsonProperty("operations") List<AuthoringChangeResponse> operations,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("decided_at") Instant decidedAt) {

    /**
     * Copies the operations so the response cannot be mutated through the list.
     */
    public AuthoringProposalResponse {
        operations = List.copyOf(operations);
    }
}
