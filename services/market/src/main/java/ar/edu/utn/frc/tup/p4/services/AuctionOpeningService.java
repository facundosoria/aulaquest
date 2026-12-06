package ar.edu.utn.frc.tup.p4.services;

/**
 * Scheduled opening of auctions (US-8394 T03, Task-8410).
 *
 * <p>Moves each due {@code SCHEDULED} auction to {@code OPEN} exactly once,
 * after revalidating it at the opening: the cohort market is enabled, the
 * base template of the lot is still active and the full duration counted from
 * the actual opening ends by the cohort cutoff. An auction that fails or
 * cannot complete that revalidation stays {@code SCHEDULED}, unchanged, and is
 * retried on the next sweep. Concurrent or repeated sweeps are resolved by
 * optimistic locking ({@code @Version}): a single run wins and the others skip
 * the auction without error.</p>
 */
public interface AuctionOpeningService {

    /**
     * Opens every due scheduled auction, each one on its own: a failure on
     * one auction is logged and never stops the others.
     */
    void openDueAuctions();
}
