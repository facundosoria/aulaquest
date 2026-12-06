package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a chest operation is not allowed in the chest's current state,
 * or a published chest receives a change of weights or prizes
 * (409 chest-state-conflict, US-12002). When the rejection is tied to a
 * field, it also travels in {@code errors[]}.
 */
@Getter
public class ChestStateConflictException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Optional name of the field the current state does not accept.
     */
    private final String field;

    /**
     * Constructs the exception.
     *
     * @param status current state of the chest
     * @param fieldName name of the rejected field, may be null for the whole operation
     * @param message explanatory error message
     */
    public ChestStateConflictException(ChestStatus status, String fieldName, String message) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_CHEST_STATE_CONFLICT,
                params("status", status == null ? null : status.name(), "field", fieldName), message);
        this.field = fieldName;
    }
}
