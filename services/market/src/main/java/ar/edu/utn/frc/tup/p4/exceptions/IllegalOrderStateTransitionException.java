package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import org.springframework.http.HttpStatus;

/**
 * Thrown when an order attempts a transition not present in the canonical
 * {@link OrderStatus} transition table.
 */
public class IllegalOrderStateTransitionException extends MarketException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with the current and attempted states.
     *
     * @param current state the order is currently in
     * @param target state the caller attempted to move to
     */
    public IllegalOrderStateTransitionException(OrderStatus current, OrderStatus target) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_ORDER_ILLEGAL_TRANSITION,
                params("from", String.valueOf(current), "to", String.valueOf(target)),
                String.format("Transición de estado inválida para la orden: no se puede pasar de '%s' a '%s'.",
                current, target));
    }
}
