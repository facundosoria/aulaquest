package ar.edu.utn.frc.tup.p4.services;

/**
 * Closing of expired auctions (US-8397, Task-8417).
 *
 * <p>Ends the bidding of every {@code OPEN} auction whose {@code ends_at} has
 * been reached: without confirmed bids it becomes {@code MARKED_DESERTED},
 * with at least one it moves to {@code EVALUATING_WINNER}, and the closing
 * moment is recorded either way. No Accounting command is emitted here.
 * Concurrent or repeated sweeps, and a professor's cancellation that came
 * first, are resolved by optimistic locking ({@code @Version}): a single
 * state change wins and the others skip the auction without error.</p>
 *
 * <p>The selection is {@code status = OPEN and ends_at <= now}, so the sweep
 * is idempotent and a restart simply picks up whatever expired while the
 * service was down.</p>
 */
public interface AuctionClosureService {

    /**
     * Closes one batch of expired open auctions, each one on its own: a
     * failure on one auction is logged and never stops the others. What does
     * not fit in the batch is closed by the next sweeps.
     */
    void closeExpiredAuctions();
}
