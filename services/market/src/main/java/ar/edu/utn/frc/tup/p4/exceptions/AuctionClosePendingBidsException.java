package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Thrown when staff asks to close an open auction while a bid or a bid
 * increase is still waiting for Accounting's answer; nothing changes and the
 * request can be retried shortly (409 auction-close-pending-bids, US-8397).
 */
public class AuctionClosePendingBidsException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Public explanation of the refusal.
     */
    public static final String DEFAULT_MESSAGE =
            "La subasta tiene ofertas pendientes de confirmación. Reintentá el cierre en unos segundos.";

    /**
     * Constructs the exception.
     */
    public AuctionClosePendingBidsException() {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_CLOSE_PENDING_BIDS, params(), DEFAULT_MESSAGE);
    }
}
