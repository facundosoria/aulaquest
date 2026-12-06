package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * One item transition entry returned inside Accounting's economic outcome snapshot.
 *
 * @param sequence monotonic transition sequence number
 * @param occurredAt timestamp when the transition occurred
 * @param itemInstanceId item instance identifier
 * @param itemName display name of the item
 * @param itemType item category type
 * @param itemEffect item effect code
 * @param iconShape item icon shape identifier
 * @param iconVariant item icon variant
 * @param transitionType transition type (e.g. RESOLVED, CHARGE_RESTORED, RECTIFICATION_RESTORED)
 * @param chargeSpent whether a charge was spent in this transition
 * @param remainingUsesAfter remaining item uses after this transition
 * @param maxCharges maximum charges of the item
 * @param resultRevision Accounting result revision associated with this transition
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record AccountingItemEntry(
        Integer sequence,

        @JsonProperty("occurred_at")
        Instant occurredAt,

        @JsonProperty("item_instance_id")
        UUID itemInstanceId,

        @JsonProperty("item_name")
        String itemName,

        @JsonProperty("item_type")
        String itemType,

        @JsonProperty("item_effect")
        String itemEffect,

        @JsonProperty("icon_shape")
        Integer iconShape,

        @JsonProperty("icon_variant")
        String iconVariant,

        @JsonProperty("transition_type")
        String transitionType,

        @JsonProperty("charge_spent")
        Boolean chargeSpent,

        @JsonProperty("remaining_uses_after")
        Integer remainingUsesAfter,

        @JsonProperty("max_charges")
        Integer maxCharges,

        @JsonProperty("result_revision")
        Integer resultRevision) {
}
