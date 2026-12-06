package ar.edu.utn.frc.tup.p4.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when an update, discard, or publish request on a collective goal
 * violates student protection constraints or lifecycle state rules
 * (409 goal-edit-not-allowed, D12, US-9465).
 */
@Getter
public class GoalEditNotAllowedException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Optional name of the field that violated the business rule.
     */
    private final String field;

    /**
     * Constructs the exception with an explanatory error message.
     *
     * @param message explanatory error message
     */
    public GoalEditNotAllowedException(String message) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_GOAL_EDIT_NOT_ALLOWED, Map.of(), message);
        this.field = null;
    }

    /**
     * Constructs the exception with the offending field name and explanatory
     * message.
     *
     * @param fieldName name of the field violating the edit rule
     * @param message explanatory error message
     */
    public GoalEditNotAllowedException(String fieldName, String message) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_GOAL_EDIT_NOT_ALLOWED, params("field", fieldName), message);
        this.field = fieldName;
    }
}
