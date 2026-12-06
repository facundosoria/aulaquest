package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Bid-visibility phase of an auction, judged by {@code AuctionPhasePolicy}
 * at a server-clock instant.
 */
public enum AuctionPhase {

    /** Other students' bids are visible. */
    VISIBLE,

    /** Closing stretch of a visible-mode auction: other students' bids are hidden. */
    FINAL_BLIND,

    /** Blind throughout: other students' bids are always hidden. */
    BLIND;

    /**
     * Tells whether other students' bids must stay hidden in this phase.
     *
     * @return {@code false} only for {@link #VISIBLE}
     */
    public boolean hidesOtherBids() {
        return switch (this) {
            case VISIBLE -> false;
            case FINAL_BLIND, BLIND -> true;
        };
    }
}
