package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a resolved {@code OrderEntity} exists but belongs to a
 * student other than the requester (P6). Unlike offer resolution, order
 * ownership is stated explicitly rather than collapsed into a {@code 404},
 * because order IDs are sequential {@code Long} PKs and enumeration is
 * trivially possible regardless of the status returned.
 */
public class OrderAccessDeniedException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public OrderAccessDeniedException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (orderId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public OrderAccessDeniedException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.MARKET_ORDER_ACCESS_DENIED, messageParams, message);
    }
}
