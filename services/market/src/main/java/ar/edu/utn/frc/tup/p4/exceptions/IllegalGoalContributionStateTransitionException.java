package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import lombok.Getter;

/**
 * Thrown when a goal contribution attempts a state transition not allowed by
 * the canonical {@link GoalContributionStatus} or
 * {@link GoalItemDeliveryStatus} transition tables (US-9464 CA2, section 4.2).
 *
 * <p>Covers both state machines owned by {@code GoalContributionEntity}:
 * when raised by a contribution status transition, {@link #current} and
 * {@link #target} hold the rejected pair while {@link #currentItemStatus}
 * and {@link #targetItemStatus} are {@code null}; when raised by an item
 * delivery status transition, the item-status fields are populated and the
 * contribution-status fields are {@code null}.</p>
 */
@Getter
public class IllegalGoalContributionStateTransitionException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /**
     * Current contribution state when the illegal transition was attempted, or
     * {@code null} when raised for an item delivery transition.
     */
    private final GoalContributionStatus current;

    /**
     * Rejected target contribution state, or {@code null} when raised for an
     * item delivery transition.
     */
    private final GoalContributionStatus target;

    /**
     * Current item delivery state when the illegal transition was attempted,
     * or {@code null} when raised for a contribution status transition.
     */
    private final GoalItemDeliveryStatus currentItemStatus;

    /**
     * Rejected target item delivery state, or {@code null} when raised for a
     * contribution status transition.
     */
    private final GoalItemDeliveryStatus targetItemStatus;

    /**
     * Builds the exception for a rejected {@link GoalContributionStatus}
     * transition.
     *
     * @param currentState current contribution state
     * @param targetState rejected target contribution state
     */
    public IllegalGoalContributionStateTransitionException(
            GoalContributionStatus currentState,
            GoalContributionStatus targetState) {
        super(String.format("Transición de estado de aporte inválida: %s -> %s",
                currentState, targetState));
        this.current = currentState;
        this.target = targetState;
        this.currentItemStatus = null;
        this.targetItemStatus = null;
    }

    /**
     * Builds the exception for a rejected {@link GoalItemDeliveryStatus}
     * transition.
     *
     * @param currentDeliveryState current item delivery state
     * @param targetDeliveryState rejected target item delivery state
     */
    public IllegalGoalContributionStateTransitionException(
            GoalItemDeliveryStatus currentDeliveryState,
            GoalItemDeliveryStatus targetDeliveryState) {
        super(String.format(
                "Transición de estado de entrega de ítem inválida: %s -> %s",
                currentDeliveryState, targetDeliveryState));
        this.current = null;
        this.target = null;
        this.currentItemStatus = currentDeliveryState;
        this.targetItemStatus = targetDeliveryState;
    }
}
