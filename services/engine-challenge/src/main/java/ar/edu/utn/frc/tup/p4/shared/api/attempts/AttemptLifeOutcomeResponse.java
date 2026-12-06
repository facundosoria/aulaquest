package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomePendingReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomeStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Authoritative life outcome of one attempt for its current result revision.
 *
 * @param attemptId attempt identifier
 * @param status PENDING, UNVERIFIED (historical, no life data), CONFIRMED_NO_LOSS or CONFIRMED_LOSS
 * @param pendingReason why an attempt that has not settled is PENDING (awaiting manual correction,
 *     hidden results or still open); null on every other response, including a closed attempt that
 *     awaits Accounting's confirmation, which is told apart by its non-null result revision
 * @param lifeDelta signed net life effect attributable to the attempt, null while PENDING
 * @param reason optional life outcome reason confirmed by Accounting, null while PENDING or absent
 * @param resultRevision current Motor result revision, null when the attempt has not closed or is masked
 * @param confirmedAt timestamp when Accounting's confirmation was recorded for the current revision, else null
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Authoritative life outcome of an attempt for its current result revision")
public record AttemptLifeOutcomeResponse(
        @Schema(description = "Attempt identifier", format = "uuid")
        @JsonProperty("attempt_id")
        UUID attemptId,

        @Schema(description = "Life outcome confirmation status")
        AttemptLifeOutcomeStatus status,

        @Schema(description = "Why the attempt is PENDING before it settles; null unless status is PENDING with no result revision")
        @JsonProperty("pending_reason")
        AttemptLifeOutcomePendingReason pendingReason,

        @Schema(description = "Signed net life effect attributable to the attempt; null while PENDING")
        @JsonProperty("life_delta")
        Integer lifeDelta,

        @Schema(description = "Optional life outcome reason confirmed by Accounting; null while PENDING")
        String reason,

        @Schema(description = "Current Motor result revision; null when not closed or masked")
        @JsonProperty("result_revision")
        Integer resultRevision,

        @Schema(description = "Timestamp when the confirmation for the current revision was recorded; null while PENDING")
        @JsonProperty("confirmed_at")
        Instant confirmedAt) {

    /**
     * Builds a pending life outcome response for an attempt that has not settled yet.
     *
     * @param attemptId attempt identifier
     * @param resultRevision current result revision, or null when the attempt has not closed or is masked
     * @param pendingReason why the attempt is pending; null when a closed attempt awaits Accounting
     * @return pending response with null delta, Accounting reason and confirmation timestamp
     */
    public static AttemptLifeOutcomeResponse pending(
            UUID attemptId, Integer resultRevision, AttemptLifeOutcomePendingReason pendingReason) {
        return new AttemptLifeOutcomeResponse(
                attemptId, AttemptLifeOutcomeStatus.PENDING, pendingReason, null, null, resultRevision, null);
    }

    /**
     * Builds a pending life outcome response for a closed attempt awaiting Accounting's confirmation.
     *
     * @param attemptId attempt identifier
     * @param resultRevision current result revision
     * @return pending response with null delta, pending reason, Accounting reason and confirmation timestamp
     */
    public static AttemptLifeOutcomeResponse pending(UUID attemptId, Integer resultRevision) {
        return pending(attemptId, resultRevision, null);
    }

    /**
     * Builds the response for a historical closure whose life effect can no longer be established.
     *
     * @param attemptId attempt identifier
     * @param resultRevision current result revision
     * @return unverified response with null delta, reason and confirmation timestamp
     */
    public static AttemptLifeOutcomeResponse unverified(UUID attemptId, Integer resultRevision) {
        return new AttemptLifeOutcomeResponse(
                attemptId, AttemptLifeOutcomeStatus.UNVERIFIED, null, null, null, resultRevision, null);
    }

    /**
     * Builds a confirmed life outcome response from Accounting's authoritative net delta.
     *
     * @param attemptId attempt identifier
     * @param netLifeDelta authoritative signed net life delta
     * @param reason confirmed life outcome reason, or null
     * @param resultRevision current result revision
     * @param confirmedAt confirmation timestamp
     * @return confirmed response
     */
    public static AttemptLifeOutcomeResponse confirmed(
            UUID attemptId, int netLifeDelta, String reason, int resultRevision, Instant confirmedAt) {
        AttemptLifeOutcomeStatus outcomeStatus = netLifeDelta < 0
                ? AttemptLifeOutcomeStatus.CONFIRMED_LOSS
                : AttemptLifeOutcomeStatus.CONFIRMED_NO_LOSS;
        return new AttemptLifeOutcomeResponse(
                attemptId, outcomeStatus, null, netLifeDelta, reason, resultRevision, confirmedAt);
    }
}
