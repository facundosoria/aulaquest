package ar.edu.utn.frc.tup.p4.attempts.fixtures;

import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;


/** Sample Accounting responses for existing reward scenarios, not production defaults. */
public final class ReservedItemFixtures {
    private ReservedItemFixtures() {
    }

    /** Supplies the explicit sample factors used by existing reward expectations.
     * @param effect sample effect
     * @return an item from the fake Accounting reservation
     */
    public static ReservedItemSnapshot sampleItem(ItemEffect effect) {
        BigDecimal factor = switch (effect) {
            case BOOST_XP -> new BigDecimal("1.5");
            case BOOST_COINS -> new BigDecimal("2");
            default -> null;
        };
        return new ReservedItemSnapshot(UUID.randomUUID(), effect.name(), factor);
    }

    /** Builds one fake transport response with the sample reward factors.
     * @param instanceId instance returned by fake Accounting
     * @param effect effect returned by fake Accounting
     * @return sample wire item
     */
    public static ReservedItem sampleReservation(UUID instanceId, String effect) {
        return new ReservedItem(instanceId, effect, sampleItem(ItemEffect.fromString(effect)).multiplier());
    }

    /** Builds sample reservations for the effects of an existing fixture.
     * @param effects stored fixture effects
     * @return complete sample item snapshots
     */
    public static List<ReservedItemSnapshot> sampleItems(String effects) {
        return ItemEffect.fromCommaSeparated(effects).stream().map(ReservedItemFixtures::sampleItem).toList();
    }
}
