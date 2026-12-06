package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Reason a student is excluded from bidding in an auction. The student can no
 * longer bid after being excluded, so {@link #WITHDRAWN} implements the
 * voluntary withdrawal of a confirmed bid (US-8395, Task-8413).
 */
public enum AuctionBidExclusionReason {
    /** The student no longer belongs to the auction course cohort. */
    UNENROLLED,

    /** The student voluntarily withdrew a confirmed bid of this auction. */
    WITHDRAWN
}
