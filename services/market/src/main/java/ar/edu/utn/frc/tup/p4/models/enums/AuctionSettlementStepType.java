package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Settlement steps of a resolved auction (US #8397, Task #12132). Each auction
 * has at most one item credit and one ledger confirmation, both for the
 * winning bid, and one release or one charge per losing bid: a charge when
 * the auction makes its losing bids pay (DEC-048), a release otherwise. The
 * order in which they run is not ratified yet, so the type carries none.
 */
public enum AuctionSettlementStepType {

    /** Delivery of the auctioned item to the winner. */
    ITEM_CREDIT,

    /** Confirmation of the winner's debit (the hold confirm). */
    LEDGER_CONFIRM,

    /** Release of a losing bid's hold, one per losing bid. */
    LOSER_RELEASE,

    /**
     * Confirmation of a losing bid's hold, one per losing bid of an auction
     * whose losing bids pay. A failure is final: the hold is gone and the
     * student keeps the coins.
     */
    LOSER_CHARGE;

    /**
     * Whether an auction has one step of this type per losing bid instead of
     * a single one for the winner.
     * @return {@code true} for {@link #LOSER_RELEASE} and {@link #LOSER_CHARGE}
     */
    public boolean isPerLosingBid() {
        return this == LOSER_RELEASE || this == LOSER_CHARGE;
    }

    /**
     * Types with one step per losing bid, the ones the loser sweep sends.
     * @return {@link #LOSER_RELEASE} and {@link #LOSER_CHARGE}
     */
    public static Set<AuctionSettlementStepType> perLosingBid() {
        return Collections.unmodifiableSet(EnumSet.of(LOSER_RELEASE, LOSER_CHARGE));
    }
}
