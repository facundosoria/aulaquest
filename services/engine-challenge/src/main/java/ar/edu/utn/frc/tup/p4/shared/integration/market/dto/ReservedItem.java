package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One reserved item instance returned by Accounting.
 *
 * @param itemInstanceId reserved instance identity
 * @param effect Accounting effect label
 * @param multiplier Accounting reward factor, required for boosts
 */
public record ReservedItem(
        @JsonProperty("item_instance_id")
        UUID itemInstanceId,

        @JsonProperty("effect")
        String effect,

        BigDecimal multiplier) {

    /** Builds an item without a reward factor, such as a shield.
     * @param instanceId reserved instance
     * @param effectName provider effect code
     */
    public ReservedItem(UUID instanceId, String effectName) {
        this(instanceId, effectName, null);
    }
}
