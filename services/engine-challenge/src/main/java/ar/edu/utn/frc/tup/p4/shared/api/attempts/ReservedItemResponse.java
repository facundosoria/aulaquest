package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One item Accounting reserved for an attempt (issue #407).
 *
 * <p>Accounting reports the instance and its effect, not the item name, so the client shows the
 * effect with its own texts.
 *
 * @param itemInstanceId reserved item instance
 * @param itemEffect effect of the item, such as {@code ABSORB_FAILURE}, or null when unknown
 * @param multiplier Accounting factor frozen at reservation, null when not recorded or not applicable
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Item reserved in Accounting for the attempt")
public record ReservedItemResponse(
        @JsonProperty("item_instance_id")
        @Schema(description = "Reserved item instance")
        UUID itemInstanceId,

        @JsonProperty("item_effect")
        @Schema(description = "Effect of the item, such as ABSORB_FAILURE; null when unknown")
        String itemEffect,

        @Schema(description = "Accounting reward factor frozen at reservation; null when not recorded or not applicable")
        BigDecimal multiplier) {

    /** Builds the historical view when no multiplier was recorded.
     * @param instanceId reserved instance
     * @param effectName stored effect
     */
    public ReservedItemResponse(UUID instanceId, String effectName) {
        this(instanceId, effectName, null);
    }
}
