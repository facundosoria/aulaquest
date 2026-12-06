package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a collective goal does not resolve to an active, non-deleted
 * goal belonging to the requested course cohort (404 goal-not-found).
 */
public class GoalNotFoundException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with an explanatory error message.
     *
     * @param message explanatory error message
     */
    public GoalNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_GOAL_NOT_FOUND, Map.of(), message);
    }
}
