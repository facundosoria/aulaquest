package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import lombok.Getter;

/**
 * Thrown when a collective goal attempts a state transition not present in
 * the canonical {@link GoalStatus} transition table, or attempts to discard
 * a non-draft goal (US-9464 CA1).
 */
@Getter
public class IllegalGoalStateTransitionException extends IllegalStateException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Current state of the goal when the transition was attempted.
     */
    private final GoalStatus current;

    /**
     * Target state the caller attempted to move to.
     */
    private final GoalStatus target;

    /**
     * Constructs the exception with current and target states. When
     * {@code targetState} is {@code null}, formats a descriptive error
     * message indicating that only DRAFT goals can be discarded.
     *
     * @param currentState state the goal is currently in
     * @param targetState state the caller attempted to move to, or {@code null}
     *         when discarding a goal
     */
    public IllegalGoalStateTransitionException(GoalStatus currentState, GoalStatus targetState) {
        super(formatMessage(currentState, targetState));
        this.current = currentState;
        this.target = targetState;
    }

    private static String formatMessage(GoalStatus currentState, GoalStatus targetState) {
        if (targetState == null) {
            return String.format(
                    "No se puede descartar la meta en estado '%s': solo las metas en estado 'DRAFT' pueden ser descartadas.",
                    currentState);
        }
        return String.format(
                "Transición de estado inválida para la meta: no se puede pasar de '%s' a '%s'.",
                currentState, targetState);
    }
}
