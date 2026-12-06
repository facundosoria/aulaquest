package ar.edu.utn.frc.tup.p4.publication.web;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Motor's request to freeze a draft. Practical observes the refs itself; the caller only identifies the draft.
 * @param challengeId the challenge to freeze
 * @param operationId idempotency key of the activation attempt
 * @param draftRevision opaque revision of the academic definition, owned by the caller and never interpreted
 * @param requestedBy the professor on whose behalf the canonical refs are read
 */
@SuppressWarnings("PMD.CommentSize")
public record FreezePublicationRequest(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("operation_id") String operationId,
        @JsonProperty("draft_revision") String draftRevision,
        @JsonProperty("requested_by") String requestedBy) {
}
