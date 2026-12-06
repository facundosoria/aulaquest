package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Origin and validity state of an attempt economic breakdown response.
 */
public enum EconomicBreakdownSource {
    /** Accounting answered and the snapshot passed validation. */
    ACCOUNTING,
    /** Attempt is not closed in Motor yet; Accounting was not called. */
    PENDING_CLOSURE,
    /** Disabled by configuration; clients use the legacy path. */
    DISABLED,
    /** Accounting could not be reached or returned a non-2xx / token failure. */
    UNAVAILABLE,
    /** Accounting snapshot failed identity or revision validation against Motor. */
    MISMATCH
}
