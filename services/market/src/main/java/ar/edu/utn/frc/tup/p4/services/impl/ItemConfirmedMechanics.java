package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.BoostEligibility;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;

/**
 * Mechanics of {@code ITEM_CONFIRMED} from an item configuration
 * (US-12004 T04): a direct purchase builds them from its offer and a chest
 * order from the stored copy of its prize, with the same rules.
 */
final class ItemConfirmedMechanics {

    /**
     * Utility class.
     */
    private ItemConfirmedMechanics() {
    }

    /**
     * Adds the mechanics of a shield or a boost to a payload; a boost copy
     * without scope or exam flag (before V46) travels as ALL and usable in
     * exams. The builder is
     * a local {@code var}, so no signature names the Lombok-generated type,
     * which the Javadoc tool cannot resolve.
     *
     * @param payload payload with its identity fields
     * @param item the item configuration
     * @return the payload with the mechanics
     * @throws IllegalStateException for a life or an unknown item type, which
     *         have no {@code ITEM_CONFIRMED}
     */
    static ItemConfirmedPayloadDto withMechanics(ItemConfirmedPayloadDto payload, AuctionItemSnapshot item) {
        ItemType itemType = item.getItemType();
        var builder = payload.toBuilder();
        if (itemType == ItemType.SHIELD) {
            builder.maxCharges(item.getCharges())
                    .applicableChallengeScope(item.getApplicableChallenges())
                    .usableInExams(Boolean.TRUE.equals(item.getUsableInExams()));
        } else if (itemType == ItemType.BOOST_XP || itemType == ItemType.BOOST_COINS) {
            builder.maxCharges(item.getBoostMode() == BoostMode.PER_EXAM ? item.getAttempts() : null)
                    .applicableChallengeScope(BoostEligibility.scopeOrDefault(item.getApplicableChallenges()))
                    .usableInExams(BoostEligibility.usableInExamsOrDefault(item.getUsableInExams()))
                    .multiplier(item.getMultiplier())
                    .durationMinutes(item.getDurationMinutes())
                    .consumptionRule(item.getConsumptionRule());
        } else {
            throw new IllegalStateException("ITEM_CONFIRMED has no mechanics for item type " + itemType);
        }
        return builder.build();
    }
}
