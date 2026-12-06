package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Exception thrown when a student attempts to cancel an order that is
 * past its cancellable window (US-9733).
 *
 * <p>Surfaced as HTTP 409 CONFLICT with RFC 9457 type
 * {@code https://tpi.utn.frc/errors/order-not-cancellable} and
 * {@code error = "ORDER_NOT_CANCELLABLE"}.</p>
 */
@Getter
public class OrderNotCancellableException extends MarketException {

    /**
     * Rejection code exposed in the RFC 9457 problem detail error attribute.
     */
    public static final String CODE = "ORDER_NOT_CANCELLABLE";

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Order identifier that could not be cancelled, or null.
     */
    private final Long orderId;

    /**
     * Status of the order at the time cancellation was attempted.
     */
    private final OrderStatus orderStatus;

    /**
     * Constructs the exception with order id and status.
     *
     * @param orderIdentifier identifier of the order
     * @param currentStatus status that prevents cancellation
     */
    public OrderNotCancellableException(Long orderIdentifier, OrderStatus currentStatus) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_ORDER_NOT_CANCELLABLE,
                params("orderId", orderIdentifier, "currentStatus", currentStatus != null ? currentStatus.name() : null),
                String.format("La orden %d no puede cancelarse porque su estado actual es %s.",
                        orderIdentifier, currentStatus));
        this.orderId = orderIdentifier;
        this.orderStatus = currentStatus;
    }

    /**
     * Constructs the exception with an explanatory message.
     *
     * @param message explanatory error message
     */
    public OrderNotCancellableException(String message) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_ORDER_NOT_CANCELLABLE, null, message);
        this.orderId = null;
        this.orderStatus = null;
    }

    /**
     * Constructs the exception with an explanatory message and root cause.
     *
     * @param message explanatory error message
     * @param cause underlying cause
     */
    public OrderNotCancellableException(String message, Throwable cause) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_ORDER_NOT_CANCELLABLE, null, message, cause);
        this.orderId = null;
        this.orderStatus = null;
    }
}
