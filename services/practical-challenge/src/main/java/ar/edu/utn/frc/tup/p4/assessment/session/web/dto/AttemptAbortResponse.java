package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Terminal technical abort with its durable cleanup acknowledgement. Repository
 * cleanup is Practical truth; compensation is never claimed here.
 *
 * @param attemptId the attempt
 * @param status ABORTED
 * @param abortKey the first applied abort identity
 * @param abortedAt instant of the abort
 * @param alreadyAborted true when this call replayed an earlier abort
 * @param reason the first applied reason
 * @param revokedSessions sessions revoked by this abort
 * @param revokedPairingCodes live codes invalidated by this abort
 * @param cleanupState NOT_REQUIRED, PENDING, CONFIRMED or PRESERVED
 * @param cleanupConfirmed true for CONFIRMED and NOT_REQUIRED
 * @param cleanupReason stable cleanup reason, may be null
 */
@Schema(description = "Technical abort acknowledged by Practical")
@SuppressWarnings("PMD.CommentSize")
public record AttemptAbortResponse(@JsonProperty("attempt_id") String attemptId,
        @JsonProperty("status") String status,
        @JsonProperty("abort_key") String abortKey,
        @JsonProperty("aborted_at") Instant abortedAt,
        @JsonProperty("already_aborted") boolean alreadyAborted,
        @JsonProperty("reason") String reason,
        @JsonProperty("revoked_sessions") int revokedSessions,
        @JsonProperty("revoked_pairing_codes") int revokedPairingCodes,
        @JsonProperty("cleanup_state") String cleanupState,
        @JsonProperty("cleanup_confirmed") boolean cleanupConfirmed,
        @JsonProperty("cleanup_reason") String cleanupReason) {

    /** Status reported by every successful abort. */
    public static final String ABORTED = "ABORTED";
}
