package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Thrown when an auction operation is not allowed in the auction's current
 * state (409 auction-state-conflict, US-8394). When the rejection is tied to a
 * field, it also travels in {@code errors[]}.
 */
@Getter
public class AuctionStateConflictException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Optional name of the field the current state does not accept.
     */
    private final String field;

    /**
     * Constructs the exception for the whole operation.
     *
     * @param status current state of the auction
     * @param message explanatory error message
     */
    public AuctionStateConflictException(AuctionStatus status, String message) {
        this(status, null, message);
    }

    /**
     * Constructs the exception for one field the current state does not accept.
     *
     * @param status current state of the auction
     * @param fieldName wire name of the rejected field, may be null
     * @param message explanatory error message
     */
    public AuctionStateConflictException(AuctionStatus status, String fieldName, String message) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_STATE_CONFLICT,
                params("status", status == null ? null : status.name(), "field", fieldName), message);
        this.field = fieldName;
    }
}
