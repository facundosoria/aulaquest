package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when an operation requires a collective goal to be in OPEN status,
 * but the goal is in another lifecycle state (409 goal-not-open).
 */
public class GoalNotOpenException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with an explanatory error message.
     *
     * @param message explanatory error message
     */
    public GoalNotOpenException(String message) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_GOAL_NOT_OPEN, Map.of(), message);
    }
}
