package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * State of one confirmed offer in the staff bid history of an auction. Every
 * confirmed total of a bid (its first hold and each raise) is one offer.
 */
public enum AuctionBidHistoryStatus {

    /** The student's current offer on the auction. */
    ACTIVE,

    /** Superseded by a later raise of the same student. */
    REPLACED,

    /** The student withdrew the bid (blind auctions). */
    WITHDRAWN,

    /** The student's current offer, and it won the auction. */
    WINNING
}
