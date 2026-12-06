package ar.edu.utn.frc.tup.p4.services;

/**
 * Dispatch of the {@code AUCTION_LOST} hold releases of the losing bids (US
 * #8397, Task #8419).
 *
 * <p>Each sweep picks the due {@code LOSER_RELEASE} settlement steps and sends
 * one {@code HOLD_RELEASE_REQUESTED} per step, or one
 * {@code HOLD_CONFIRM_REQUESTED} per {@code LOSER_CHARGE} step of an auction
 * whose losing bids pay (DEC-048), in a transaction of its own
 * that also records the attempt on the step. It never schedules a retry: a
 * step is due only when it is pending or when someone set its next attempt,
 * so the retry policy stays outside this service. It never changes the state
 * of the auction.</p>
 */
public interface AuctionLoserReleaseService {

    /**
     * Dispatches one batch of due releases, each one on its own: a failure on
     * one step is logged and never stops the others. What does not fit in the
     * batch is dispatched by the next sweeps.
     */
    void dispatchDueReleases();
}
