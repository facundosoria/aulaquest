package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Final outcome announced by {@code AUCTION_CLOSED} (US-8395 / Task-11471).
 */
public enum AuctionClosedOutcome {

    /**
     * The winner was charged, the item delivered and every loser released:
     * the auction is {@code CLOSED}.
     */
    SOLD,

    /**
     * The auction ended without a confirmed bid ({@code MARKED_DESERTED}).
     */
    DESERTED
}
