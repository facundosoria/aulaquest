package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a life purchase would exceed the life cap (PAR-12), before any
 * hold is created or any order is persisted (US-6268 T02). Surfaced as HTTP
 * 422 with reason {@link OrderRejectionReason#LIFE_CAP_REACHED}: the student
 * is never charged for lives Accounting would not credit.
 */
@Getter
public class LifeCapReachedException extends MarketException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Lives the student may still buy, {@code max(0, maxLives - currentLives)}.
     */
    private final int remainingLives;

    /**
     * Constructs the exception with its student-facing message.
     *
     * @param message student-facing Spanish message
     * @param remaining value of {@link #remainingLives}: lives the
     *                  student may still buy
     */
    public LifeCapReachedException(String message, int remaining) {
        this(message, remaining, params("purchasableLives", remaining));
    }

    /**
     * Constructs the exception with its student-facing message and the
     * message params ({@code requestedLives}, {@code purchasableLives},
     * {@code maxLives}) (US-9515).
     *
     * @param message student-facing Spanish message
     * @param remaining value of {@link #remainingLives}
     * @param messageParams variable data of the message
     */
    public LifeCapReachedException(String message, int remaining, Map<String, Object> messageParams) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, MarketErrorCode.MARKET_LIFE_CAP_REACHED, messageParams, message);
        this.remainingLives = remaining;
    }

    /**
     * Returns the typed rejection reason.
     *
     * @return always {@link OrderRejectionReason#LIFE_CAP_REACHED}
     */
    public OrderRejectionReason getReason() {
        return OrderRejectionReason.LIFE_CAP_REACHED;
    }
}
