package ar.edu.utn.frc.tup.p4.services;

/**
 * Retry sweep of the auction settlement (US #8397, Task #8419; decision D3):
 * sends again the winner steps that got no answer or failed by a transient
 * cause, and closes the auctions whose settlement is complete. The loser
 * releases are retried by {@link AuctionLoserReleaseService}.
 */
public interface AuctionSettlementRetryService {

    /**
     * Retries every due winner step once, in bounded batches, and fails the
     * auction of a step whose attempts ran out. No failure of one step stops
     * the others.
     */
    void retryDueSteps();

    /**
     * Closes the auctions that are releasing losers and have nothing left to
     * settle (or, when cancelled, nothing left to release). It is the net for
     * the answers that did not close the auction themselves.
     */
    void closeSettledAuctions();
}
