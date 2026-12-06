package ar.edu.utn.frc.tup.p4.services;

/**
 * Winner evaluation of closed auctions (US-8397, Task-8418).
 *
 * <p>For every auction in {@code EVALUATING_WINNER} whose settlement is not
 * registered yet, it resolves the winner among the confirmed bids (ACTIVE,
 * OUTBID or WINNING) with {@link AuctionWinnerResolver}, stores
 * {@code winner_bid_id} and {@code final_amount} on the auction and registers
 * the settlement steps with every other confirmed bid as a loser. Repeated or
 * concurrent sweeps never redraw, never change the winner and never duplicate
 * a step: the resolver and the ledger are idempotent and the auction row is
 * guarded by optimistic locking ({@code @Version}).</p>
 *
 * <p>Nothing else happens here. The auction stays in
 * {@code EVALUATING_WINNER} with its winner and its settlement registered
 * until the settlement execution lands: no state transition, no bid status
 * change and no outbox or Kafka message is produced, because the order of the
 * credit and the confirmation is pending ratification.</p>
 */
public interface AuctionWinnerEvaluationService {

    /**
     * Evaluates one batch of auctions awaiting their winner, each one on its
     * own: a failure on one auction is logged and never stops the others.
     * What does not fit in the batch is evaluated by the next sweeps.
     */
    void evaluateWinners();
}
