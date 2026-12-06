package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Aggregated per-item-instance summary inside an attempt's economic breakdown.
 *
 * @param itemInstanceId item instance identifier
 * @param itemName display name from the latest transition entry
 * @param itemType item category type from the latest transition entry
 * @param itemEffect item effect code from the latest transition entry
 * @param iconShape icon shape identifier from the latest transition entry
 * @param iconVariant icon variant from the latest transition entry
 * @param netChargesSpent charges spent minus restored charges across the attempt's entries
 * @param remainingUsesAfter remaining item uses after the latest transition entry
 * @param maxCharges maximum charges of the item from the latest transition entry
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
@Schema(description = "Aggregated per-item-instance summary of item transitions in the attempt")
public record AttemptEconomicItemSummaryResponse(
        @Schema(description = "Item instance identifier", format = "uuid")
        @JsonProperty("item_instance_id")
        UUID itemInstanceId,

        @Schema(description = "Item display name")
        @JsonProperty("item_name")
        String itemName,

        @Schema(description = "Item category type")
        @JsonProperty("item_type")
        String itemType,

        @Schema(description = "Item effect code")
        @JsonProperty("item_effect")
        String itemEffect,

        @Schema(description = "Item icon shape identifier")
        @JsonProperty("icon_shape")
        Integer iconShape,

        @Schema(description = "Item icon variant")
        @JsonProperty("icon_variant")
        String iconVariant,

        @Schema(description = "Net charges spent (charges spent minus restored entries)")
        @JsonProperty("net_charges_spent")
        int netChargesSpent,

        @Schema(description = "Remaining uses after the latest transition")
        @JsonProperty("remaining_uses_after")
        Integer remainingUsesAfter,

        @Schema(description = "Maximum charges of the item")
        @JsonProperty("max_charges")
        Integer maxCharges) {
}
