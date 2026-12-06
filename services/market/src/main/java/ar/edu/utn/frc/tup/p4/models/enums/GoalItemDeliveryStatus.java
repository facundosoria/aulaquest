package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * State machine for the delivery of platform item rewards to individual
 * contributors (US-9464 CA2, section 4.2).
 *
 * <p>Contributions to goals with {@link GoalBenefitType#EXTERNAL} are
 * initialized with {@link #NOT_APPLICABLE}. Contributions to goals with
 * {@link GoalBenefitType#ITEM} start at {@link #PENDING} and progress through
 * delivery upon goal fulfillment.</p>
 */
public enum GoalItemDeliveryStatus {

    /**
     * Item delivery is not applicable for this contribution (e.g. the goal
     * awards an external benefit rather than a platform item reward).
     * Terminal state.
     */
    NOT_APPLICABLE,

    /**
     * Initial delivery status for goals with an item reward; awaiting goal
     * fulfillment and settlement.
     */
    PENDING,

    /**
     * Item provision requested to Inventario / Accounting via
     * {@code ITEM_CONFIRMED}.
     */
    ITEM_REQUESTED,

    /**
     * Item successfully credited to the student's inventory via
     * {@code ITEM_CREDITED}. Terminal state.
     */
    ITEM_CREDITED,

    /**
     * Item credit failed or timed out without confirmation from Accounting
     * (section 5.4 point 6). Left for manual resolution; only a late
     * {@code ITEM_CREDITED} moves it on, to {@link #ITEM_CREDITED}
     * (US-9474 T04).
     */
    ITEM_FAILED;

    /**
     * Canonical transition table: each state mapped to valid target states.
     */
    private static final Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> VALID_TRANSITIONS;

    static {
        Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> transitions = new EnumMap<>(GoalItemDeliveryStatus.class);
        transitions.put(NOT_APPLICABLE, EnumSet.noneOf(GoalItemDeliveryStatus.class));
        transitions.put(PENDING, EnumSet.of(ITEM_REQUESTED));
        transitions.put(ITEM_REQUESTED, EnumSet.of(ITEM_CREDITED, ITEM_FAILED));
        transitions.put(ITEM_CREDITED, EnumSet.noneOf(GoalItemDeliveryStatus.class));
        transitions.put(ITEM_FAILED, EnumSet.of(ITEM_CREDITED));
        VALID_TRANSITIONS = Collections.unmodifiableMap(transitions);
    }

    /**
     * Indicates whether moving from this state to the given target is allowed.
     *
     * @param target candidate destination state; a null target is never allowed
     * @return true when the ordered pair belongs to the transition table
     */
    public boolean canTransitionTo(GoalItemDeliveryStatus target) {
        return target != null && VALID_TRANSITIONS.getOrDefault(this, Collections.emptySet()).contains(target);
    }

    /**
     * Indicates whether this status is terminal.
     *
     * @return true if this status has no valid outgoing transitions
     */
    public boolean isTerminal() {
        return VALID_TRANSITIONS.getOrDefault(this, Collections.emptySet()).isEmpty();
    }
}
