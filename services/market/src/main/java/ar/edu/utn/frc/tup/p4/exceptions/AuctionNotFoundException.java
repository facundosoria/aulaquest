package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when an auction does not exist in the requested course, including an
 * auction of another course (404 auction-not-found, US-8394).
 */
public class AuctionNotFoundException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with an explanatory error message.
     *
     * @param message explanatory error message
     */
    public AuctionNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_AUCTION_NOT_FOUND, Map.of(), message);
    }
}
