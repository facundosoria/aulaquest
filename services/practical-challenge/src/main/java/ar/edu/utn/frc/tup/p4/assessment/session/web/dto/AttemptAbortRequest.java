package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Durable, idempotent technical abort sent by the Motor (or produced by
 * Practical's own technical limit). It never carries an academic consequence.
 *
 * @param attemptId the attempt being aborted
 * @param abortKey idempotency identity of the abort
 * @param reason stable technical reason
 * @param detail bounded diagnostic detail, never a secret
 */
@Schema(description = "Technical abort of a practical attempt")
@SuppressWarnings("PMD.CommentSize")
public record AttemptAbortRequest(@JsonProperty("attempt_id") String attemptId,
        @JsonProperty("abort_key") String abortKey,
        @JsonProperty("reason") String reason,
        @JsonProperty("detail") String detail) {
}
