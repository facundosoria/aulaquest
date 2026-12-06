package ar.edu.utn.frc.tup.p4.services;

/**
 * Expires purchase orders stuck in {@code HOLD_REQUESTED} past their timeout
 * (US-10510). Invoked once per hold request timeout job tick; one order's failure
 * never aborts the batch.
 */
public interface HoldRequestTimeoutService {

    /**
     * Selects one bounded, keyset-paged batch of orders at {@code HOLD_REQUESTED}
     * whose {@code updatedAt} is older than the configured timeout, and moves each
     * to {@code EXPIRED} via {@link OrderHoldService#expireHold}. A failure is
     * logged and skipped; the remaining orders of the page are still attempted.
     */
    void expireTimedOutHoldRequests();
}
