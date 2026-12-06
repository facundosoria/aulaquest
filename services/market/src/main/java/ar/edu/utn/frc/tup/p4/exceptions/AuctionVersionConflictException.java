package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Thrown when the {@code version} sent in the body is not the auction's
 * current one, or a concurrent write won the race; nothing changes
 * (409 auction-version-conflict, US-8394).
 */
public class AuctionVersionConflictException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Public explanation shared by every version conflict.
     */
    public static final String DEFAULT_MESSAGE =
            "La subasta fue modificada por otra operación. Volvé a consultarla y reintentá con su versión actual.";

    /**
     * Constructs the exception for a stale version.
     *
     * @param currentVersion current version of the auction, may be null when unknown
     * @param cause underlying optimistic locking failure, may be null
     */
    public AuctionVersionConflictException(Long currentVersion, Throwable cause) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_VERSION_CONFLICT,
                params("currentVersion", currentVersion), DEFAULT_MESSAGE, cause);
    }
}
