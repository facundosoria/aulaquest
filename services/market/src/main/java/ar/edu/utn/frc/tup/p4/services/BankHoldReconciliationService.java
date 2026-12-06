package ar.edu.utn.frc.tup.p4.services;

/**
 * Reconciles lapsed {@code HOLD_GRANTED} orders against Banco (change 4,
 * proposal §1/§2): the deferred {@code HOLD_GRANTED -> EXPIRED} TTL edge of
 * the hold lifecycle. Invoked once per reconciliation job scheduler tick;
 * never aborts the batch because one candidate order's Banco query or
 * expiry action failed (proposal §2, "one order's failure never aborts the
 * batch").
 */
public interface BankHoldReconciliationService {

    /**
     * Selects one bounded, keyset-paged batch of lapsed {@code HOLD_GRANTED}
     * candidates, queries Banco for each hold's current status with no
     * active transaction, and acts on the answer per the proposal's
     * per-order decision table. A single order's failure is logged and
     * skipped; every remaining candidate in the same page is still
     * attempted.
     */
    void reconcileLapsedGrantedHolds();
}
