package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * State machine for collective goals: the 7 valid states and the canonical
 * transition table (US-9464 CA1, section 4.1).
 *
 * <p>Every ordered pair not present in the canonical table is invalid,
 * including self-transitions. Discarding a {@link #DRAFT} goal is represented
 * by a logical delete ({@code deleted = true}), not as a state transition.</p>
 */
public enum GoalStatus {

    /**
     * Draft goal created by a professor. Not visible to students. Can be
     * published or discarded (logical delete).
     */
    DRAFT,

    /**
     * Published goal open for student contributions.
     */
    OPEN,

    /**
     * Target amount reached; batch settlement in progress with Accounting.
     * Temporary state awaiting batch charge confirmation.
     */
    SETTLING,

    /**
     * Target amount reached and batch settlement confirmed. Goal fulfilled.
     * Terminal state.
     */
    FUNDED,

    /**
     * ClosesAt passed without reaching the target amount when the failure
     * policy is {@code FORFEIT}, or a settlement charge was rejected past
     * the deadline (US-9474 T02). Batch forfeiture debit in progress with
     * Accounting.
     */
    FORFEITING,

    /**
     * Goal failed without reaching the target amount (due to closing with
     * {@code REFUND}, confirmed forfeiture debit, or rejected settlement past
     * deadline). Terminal state.
     */
    FAILED,

    /**
     * Goal cancelled by the professor before closing, or automatically
     * cancelled because the course cohort was archived. All holds released
     * without loss. Terminal state.
     */
    CANCELLED;

    /**
     * Canonical transition table: each state mapped to valid target states.
     */
    private static final Map<GoalStatus, Set<GoalStatus>> VALID_TRANSITIONS;

    static {
        Map<GoalStatus, Set<GoalStatus>> transitions = new EnumMap<>(GoalStatus.class);
        transitions.put(DRAFT, EnumSet.of(OPEN));
        transitions.put(OPEN, EnumSet.of(SETTLING, FAILED, FORFEITING, CANCELLED));
        transitions.put(SETTLING, EnumSet.of(FUNDED, OPEN, FAILED, CANCELLED, FORFEITING));
        transitions.put(FORFEITING, EnumSet.of(FAILED, CANCELLED));
        transitions.put(FUNDED, EnumSet.noneOf(GoalStatus.class));
        transitions.put(FAILED, EnumSet.noneOf(GoalStatus.class));
        transitions.put(CANCELLED, EnumSet.noneOf(GoalStatus.class));
        VALID_TRANSITIONS = Collections.unmodifiableMap(transitions);
    }

    /**
     * Indicates whether moving from this state to the given target is allowed.
     *
     * @param target candidate destination state; a null target is never allowed
     * @return true when the ordered pair belongs to the transition table
     */
    public boolean canTransitionTo(GoalStatus target) {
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
