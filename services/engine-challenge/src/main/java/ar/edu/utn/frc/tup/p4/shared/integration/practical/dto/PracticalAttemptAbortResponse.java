package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Answer of the idempotent practical technical-abort command.
 *
 * @param attemptId Motor attempt identity
 * @param status remote status, ABORTED on success
 * @param abortKey applied abort identity
 * @param abortedAt instant the abort was applied
 * @param alreadyAborted whether this answer replayed an existing abort
 * @param reason applied abort reason
 * @param revokedSessions sessions revoked by the abort
 * @param revokedPairingCodes pairing codes revoked by the abort
 * @param cleanupState NOT_REQUIRED, PENDING, CONFIRMED or PRESERVED
 * @param cleanupConfirmed whether repository cleanup is finished
 * @param cleanupReason stable cleanup reason, or null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptAbortResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("status")
        String status,

        @JsonProperty("abort_key")
        UUID abortKey,

        @JsonProperty("aborted_at")
        Instant abortedAt,

        @JsonProperty("already_aborted")
        boolean alreadyAborted,

        @JsonProperty("reason")
        String reason,

        @JsonProperty("revoked_sessions")
        Integer revokedSessions,

        @JsonProperty("revoked_pairing_codes")
        Integer revokedPairingCodes,

        @JsonProperty("cleanup_state")
        String cleanupState,

        @JsonProperty("cleanup_confirmed")
        Boolean cleanupConfirmed,

        @JsonProperty("cleanup_reason")
        String cleanupReason) {
}
