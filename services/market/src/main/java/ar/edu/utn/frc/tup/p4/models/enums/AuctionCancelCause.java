package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Why an opened auction was cancelled, as announced by
 * {@code AUCTION_CANCELLED} (US-8395 / Task-11471).
 */
public enum AuctionCancelCause {

    /**
     * The course staff cancelled the auction.
     */
    STAFF,

    /**
     * The cohort of the course was archived.
     */
    COURSE_ARCHIVED,

    /**
     * Cancelled by any other path, such as an administrator's decision on a
     * failed settlement; detected from the committed {@code CANCELLED} state.
     */
    ADMINISTRATIVE
}
