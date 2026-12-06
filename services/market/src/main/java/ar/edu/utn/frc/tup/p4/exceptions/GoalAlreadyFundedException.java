package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a contribution targets a collective goal that already reached
 * its target amount (409 goal-already-funded, US-9473).
 */
public class GoalAlreadyFundedException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the given goal.
     *
     * @param goalId identifier of the collective goal
     */
    public GoalAlreadyFundedException(Long goalId) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_GOAL_ALREADY_FUNDED, Map.of(),
                String.format("La meta '%d' ya alcanzó su monto.", goalId));
    }
}
