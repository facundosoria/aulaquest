package ar.edu.utn.frc.tup.p4.shared.domain.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import java.util.List;

/** Versioned challenge rules for selecting inventory items during an attempt.
 * @param itemsAllowed whether any inventory item may be reserved
 * @param allowedEffects accepted effect codes; empty permits all when items
 *     are enabled
 * @param maxItemsPerAttempt maximum item count, null for no limit
 */
public record ItemReservationPolicy(boolean itemsAllowed, List<String> allowedEffects, Integer maxItemsPerAttempt) {

    /** Copies the allowed effects so a provisioning request keeps its original rules. */
    public ItemReservationPolicy {
        allowedEffects = List.copyOf(allowedEffects);
    }

    /** The policy used by challenge versions created before item settings existed.
     * @return unrestricted item selection
     */
    public static ItemReservationPolicy unrestricted() {
        return new ItemReservationPolicy(true, List.of(), null);
    }

    /**
     * The policy used when items are explicitly forbidden by settings.
     *
     * @return policy with items disallowed and count zero
     */
    public static ItemReservationPolicy disabled() {
        return new ItemReservationPolicy(false, List.of(), 0);
    }

    /**
     * Verifies whether a requested item effect is allowed under this policy.
     *
     * @param effect the item effect identifier or alias to verify
     * @return true if permitted, false if items disallowed or excluded
     */
    public boolean permitsEffect(String effect) {
        if (!itemsAllowed || effect == null || effect.isBlank()) {
            return false;
        }
        if (allowedEffects.isEmpty()) {
            return true;
        }
        String target = effect.trim();
        String targetCanonical = AllowedItemEffect.canonicalAliasOf(target);
        for (String allowed : allowedEffects) {
            if (allowed.equalsIgnoreCase(target)
                    || (targetCanonical != null
                    && targetCanonical.equalsIgnoreCase(AllowedItemEffect.canonicalAliasOf(allowed)))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Verifies whether a candidate item count conforms to configured limits.
     *
     * @param count the number of items being reserved
     * @return true if non-negative and within attempt limits, false otherwise
     */
    public boolean permitsCount(int count) {
        if (count < 0) {
            return false;
        }
        if (!itemsAllowed) {
            return count == 0;
        }
        return maxItemsPerAttempt == null || count <= maxItemsPerAttempt;
    }
}
