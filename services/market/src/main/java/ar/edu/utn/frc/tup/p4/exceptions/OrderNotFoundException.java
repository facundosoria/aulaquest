package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when an {@code orderId} does not resolve to a non-deleted order owned
 * by the requesting student (nonexistent, foreign, or soft-deleted; see D5).
 * The three causes are deliberately indistinguishable so that no response lets
 * a caller enumerate order identifiers.
 */
public class OrderNotFoundException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public OrderNotFoundException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (orderId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public OrderNotFoundException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_ORDER_NOT_FOUND, messageParams, message);
    }
}
