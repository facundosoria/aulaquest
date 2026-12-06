package ar.edu.utn.frc.tup.p4.services;

/**
 * Start of the winner settlement of evaluated auctions (US #8397, Task #8418;
 * decision D2).
 *
 * <p>For every auction in {@code EVALUATING_WINNER} whose settlement is
 * registered, a sweep extends the winner's hold expiry, moves the auction to
 * {@code CONFIRMING_LEDGER} and requests the charge of the winner's hold
 * ({@code HOLD_CONFIRM_REQUESTED}), recording the attempt on the
 * {@code LEDGER_CONFIRM} step in the same transaction. The answers then move
 * the auction on (see {@code AuctionWinnerSettlementAnswerHandler}). The sweep
 * never retries: a step without an answer stays in flight.</p>
 */
public interface AuctionWinnerSettlementService {

    /**
     * Starts one batch of settlements, each one on its own: a failure on one
     * auction is logged and never stops the others. What does not fit in the
     * batch is started by the next sweeps.
     */
    void startSettlements();
}
