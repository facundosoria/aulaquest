package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Mark set on a {@link OrderStatus#CONFIRMED} order whose settlement needs
 * follow-up after the purchase itself ended (US-6268 T04). Kept apart from
 * {@link OrderStatus} on purpose: the order did complete its charge, and the
 * status column's database check is not widened by {@code ddl-auto=update}.
 */
public enum OrderSettlementMark {

    /**
     * Coins were debited but Accounting did not credit the lives
     * ({@code LIFE_PURCHASE_REJECTED}). The refund is not automatic: an ADMIN
     * requests it from BackOffice as a reversal of the order's debit
     * ({@code COIN_LEDGER_REVERSAL_REQUESTED}), accepted only while the
     * account is active.
     */
    SETTLED_UNCREDITED
}
