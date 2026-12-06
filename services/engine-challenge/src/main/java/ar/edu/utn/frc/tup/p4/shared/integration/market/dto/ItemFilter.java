package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Item selection rules sent to Accounting with an attempt reservation.
 * @param itemsAllowed whether any equipped items may be reserved
 * @param allowedEffects exact Accounting effect codes, empty for all effects
 * @param maxItems maximum distinct item instances, null for no limit
 */
public record ItemFilter(
        @JsonProperty("items_allowed")
        boolean itemsAllowed,

        @JsonProperty("allowed_effects")
        List<String> allowedEffects,

        @JsonProperty("max_items")
        Integer maxItems) {
}
