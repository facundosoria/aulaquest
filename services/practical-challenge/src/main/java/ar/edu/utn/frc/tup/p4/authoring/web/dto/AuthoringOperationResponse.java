package ar.edu.utn.frc.tup.p4.authoring.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/* Safe view of an operation: no snapshot, instruction or provider data. */
public record AuthoringOperationResponse(
        @JsonProperty("operation_id") String operationId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("status") String status,
        @JsonProperty("base_revision") String baseRevision,
        @JsonProperty("snapshot_sha256") String snapshotSha256,
        @JsonProperty("proposal_id") String proposalId,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("error_code") String errorCode) {
}
