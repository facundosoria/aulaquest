package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * States of a student's auction bid (US #11436 T01, DEC-038): the business
 * states of the auction design plus the hold saga ones. The transitions
 * between them belong to the bidding task (#8412), so none are enforced yet.
 */
public enum AuctionBidStatus {

    /** The coin hold for the bid was requested to Accounting and is in flight. */
    HOLD_REQUESTED,

    /** The hold was granted: the bid is the student's current offer. */
    ACTIVE,

    /** Another student's bid beat this one; its hold is kept until closing. */
    OUTBID,

    /**
     * The student voluntarily withdrew the confirmed bid (US-8395, Task-8413)
     * and its hold is being released: the state is the pending-refund one, so
     * the bid no longer counts as confirmed until Accounting answers
     * {@code HOLD_RELEASED} and it becomes {@link #RELEASED}.
     */
    WITHDRAWN,

    /** The bid won the auction; its hold is the one confirmed on settlement. */
    WINNING,

    /** The hold was released (lost, cancelled or withdrawn) or expired. */
    RELEASED,

    /** Accounting rejected the hold, so the bid never held coins. */
    REJECTED,

    /**
     * The bid lost an auction whose losing bids pay (DEC-048) and Accounting
     * confirmed its hold: the coins were charged. It no longer counts as a
     * confirmed or live bid.
     */
    CHARGED;

    /**
     * States of a confirmed bid, one whose hold Accounting granted
     * (Task-8417): an expired auction with any of them goes to winner
     * evaluation instead of being marked deserted.
     */
    private static final Set<AuctionBidStatus> CONFIRMED_STATES =
            Collections.unmodifiableSet(EnumSet.of(ACTIVE, OUTBID, WINNING));

    /**
     * Indicates whether the bid is confirmed, so it counts at the closing.
     * A requested, released, rejected or charged hold does not.
     *
     * @return true for {@link #ACTIVE}, {@link #OUTBID} and {@link #WINNING}
     */
    public boolean isConfirmed() {
        return CONFIRMED_STATES.contains(this);
    }

    /**
     * Returns the states of a confirmed bid, for the closing query.
     *
     * @return read-only set of {@link #ACTIVE}, {@link #OUTBID} and {@link #WINNING}
     */
    public static Set<AuctionBidStatus> confirmed() {
        return CONFIRMED_STATES;
    }
}
