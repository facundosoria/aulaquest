package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Which best bid of an auction a caller may see, decided from the auction
 * phase and the caller view (US-8396 T01 / Task-8415): the live best, the best
 * frozen at the start of the final blind phase, or none.
 */
public enum BestBidVisibility {

    /** The best bid is not shown and its key is omitted from the response. */
    HIDDEN,

    /** The live best bid is shown, or {@code null} when no bid counts yet. */
    LIVE,

    /**
     * The best bid frozen at the start of the final blind phase, or
     * {@code null} when no revision was confirmed before it; never the live
     * best.
     */
    FROZEN;

    /**
     * Decides the projection of the best bid. The explicit staff flag is what
     * reveals a sealed phase, so a defaulted {@code false} never leaks a bid.
     *
     * @param phase bid-visibility phase of the auction
     * @param staffView {@code true} when the caller is course staff or an admin
     * @return {@link #LIVE} for staff and for the visible phase,
     *         {@link #FROZEN} for a student in the final blind phase,
     *         otherwise {@link #HIDDEN}
     */
    public static BestBidVisibility of(AuctionPhase phase, boolean staffView) {
        if (staffView) {
            return LIVE;
        }
        return switch (phase) {
            case VISIBLE -> LIVE;
            case FINAL_BLIND -> FROZEN;
            case BLIND -> HIDDEN;
        };
    }
}
