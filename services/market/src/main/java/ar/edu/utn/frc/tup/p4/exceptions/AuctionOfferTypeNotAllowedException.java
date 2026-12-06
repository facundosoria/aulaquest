package ar.edu.utn.frc.tup.p4.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when the launch would auction a lot whose template has a type an
 * auction cannot carry, like a life (US-5347, Taiga #5349 / #5350): 400
 * {@link MarketErrorCode#MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED}.
 */
@Getter
public class AuctionOfferTypeNotAllowedException extends MarketException {

    /** Serial version UID for serialization. */
    private static final long serialVersionUID = 1L;

    /** Default offending field name. */
    public static final String DEFAULT_FIELD = "lot.template_id";

    /** Name of the offending field. */
    private final String field;

    /**
     * Constructs the exception with the default field name
     * {@code lot.template_id}.
     *
     * @param message explanatory error message
     */
    public AuctionOfferTypeNotAllowedException(String message) {
        this(DEFAULT_FIELD, message);
    }

    /**
     * Constructs the exception with the specified field and explanatory message.
     *
     * @param fieldName name of the offending field
     * @param message explanatory error message
     */
    public AuctionOfferTypeNotAllowedException(String fieldName, String message) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED, Map.of(), message);
        this.field = fieldName != null ? fieldName : DEFAULT_FIELD;
    }
}
