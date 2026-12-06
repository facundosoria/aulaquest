package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Ordered item transition entry inside an attempt's economic breakdown.
 *
 * @param sequence monotonic transition sequence number
 * @param occurredAt timestamp when the transition occurred
 * @param itemInstanceId item instance identifier
 * @param transitionType transition type (e.g. RESOLVED, CHARGE_RESTORED, RECTIFICATION_RESTORED)
 * @param chargeSpent whether a charge was spent in this transition
 * @param remainingUsesAfter remaining item uses after this transition
 * @param maxCharges maximum charges of the item
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Item transition entry ordered by sequence")
public record AttemptEconomicItemEntryResponse(
        @Schema(description = "Monotonic transition sequence number")
        Integer sequence,

        @Schema(description = "Timestamp when the transition occurred")
        @JsonProperty("occurred_at")
        Instant occurredAt,

        @Schema(description = "Item instance identifier", format = "uuid")
        @JsonProperty("item_instance_id")
        UUID itemInstanceId,

        @Schema(description = "Transition type")
        @JsonProperty("transition_type")
        String transitionType,

        @Schema(description = "Whether a charge was spent in this transition")
        @JsonProperty("charge_spent")
        Boolean chargeSpent,

        @Schema(description = "Remaining uses after this transition")
        @JsonProperty("remaining_uses_after")
        Integer remainingUsesAfter,

        @Schema(description = "Maximum charges of the item")
        @JsonProperty("max_charges")
        Integer maxCharges) {
}
