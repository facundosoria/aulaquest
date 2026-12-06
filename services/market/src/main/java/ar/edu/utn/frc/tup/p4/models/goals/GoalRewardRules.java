package ar.edu.utn.frc.tup.p4.models.goals;

import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Item types and boost modes a collective goal can reward (D28): shields,
 * and XP or coins boosts only in {@link BoostMode#PER_EXAM} mode. The goal
 * save and the management listing filtered by {@code purpose=GOAL_REWARD}
 * (tpi-market#353) both decide with these constants.
 */
public final class GoalRewardRules {

    /** Types accepted whatever their boost mode. */
    public static final Set<ItemType> ANY_MODE_TYPES = Collections.unmodifiableSet(EnumSet.of(ItemType.SHIELD));

    /** Types accepted only with {@link #BOOST_MODE}. */
    public static final Set<ItemType> BOOST_TYPES =
            Collections.unmodifiableSet(EnumSet.of(ItemType.BOOST_XP, ItemType.BOOST_COINS));

    /** The only boost mode a goal reward can have. */
    public static final BoostMode BOOST_MODE = BoostMode.PER_EXAM;

    private GoalRewardRules() {
    }

    /**
     * Tells whether a goal can reward an item of this type and mode.
     *
     * @param itemType item type, may be {@code null}
     * @param boostMode boost mode, {@code null} for non-boosts
     * @return whether the item is a shield or a per-exam boost
     */
    public static boolean accepts(ItemType itemType, BoostMode boostMode) {
        return ANY_MODE_TYPES.contains(itemType) || BOOST_TYPES.contains(itemType) && boostMode == BOOST_MODE;
    }
}
