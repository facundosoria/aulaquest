package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * State machine for individual goal contributions: the 6 valid states and the
 * canonical transition table (US-9464 CA2, section 4.2).
 *
 * <p>Every ordered pair not present in the canonical table is invalid,
 * including self-transitions. When an illegal state transition is attempted
 * on a contribution entity (T03), a dedicated runtime exception
 * ({@code IllegalGoalContributionStateTransitionException}, sibling to
 * {@code IllegalGoalStateTransitionException}) is thrown to preserve
 * separation of concerns between the goal aggregate and child contribution
 * entities.</p>
 */
public enum GoalContributionStatus {

    /**
     * Initial coin hold requested to Accounting (or re-requested after a
     * previous rejection). Hold is in-flight.
     */
    HOLD_REQUESTED,

    /**
     * Coin hold active and confirmed by Accounting.
     */
    HELD,

    /**
     * Hold increase requested to Accounting for an additional contribution in
     * free mode. Pending confirmation or rejection from Accounting.
     */
    INCREASE_REQUESTED,

    /**
     * Initial hold request rejected by Accounting (e.g. insufficient
     * balance). The student may retry the contribution on the same row.
     */
    REJECTED,

    /**
     * Coin hold debited and settled upon goal fulfillment or forfeiture.
     * Terminal state.
     */
    CHARGED,

    /**
     * Coin hold released upon goal failure (refund policy), cancellation,
     * student unenrollment, or late arrival. Terminal state.
     */
    RELEASED;

    /**
     * Canonical transition table: each state mapped to valid target states.
     */
    private static final Map<GoalContributionStatus, Set<GoalContributionStatus>> VALID_TRANSITIONS;

    static {
        Map<GoalContributionStatus, Set<GoalContributionStatus>> transitions =
                new EnumMap<>(GoalContributionStatus.class);
        transitions.put(HOLD_REQUESTED, EnumSet.of(HELD, REJECTED));
        transitions.put(REJECTED, EnumSet.of(HOLD_REQUESTED));
        transitions.put(HELD, EnumSet.of(INCREASE_REQUESTED, CHARGED, RELEASED));
        transitions.put(INCREASE_REQUESTED, EnumSet.of(HELD));
        transitions.put(CHARGED, EnumSet.noneOf(GoalContributionStatus.class));
        transitions.put(RELEASED, EnumSet.noneOf(GoalContributionStatus.class));
        VALID_TRANSITIONS = Collections.unmodifiableMap(transitions);
    }

    /**
     * Indicates whether moving from this state to the given target is allowed.
     *
     * @param target candidate destination state; a null target is never allowed
     * @return true when the ordered pair belongs to the transition table
     */
    public boolean canTransitionTo(GoalContributionStatus target) {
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

    /**
     * Indicates whether this contribution represents an in-flight hold request
     * awaiting confirmation or rejection from Accounting (section 3.3, D15).
     *
     * @return true when status is {@link #HOLD_REQUESTED} or
     *         {@link #INCREASE_REQUESTED}
     */
    public boolean isInFlight() {
        return this == HOLD_REQUESTED || this == INCREASE_REQUESTED;
    }
}
