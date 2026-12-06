package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;

/**
 * Applies Accounting's {@code LIFE_PURCHASE_REJECTED} to the order it
 * belongs to (US-6268 T04): the coins were debited but the lives were not
 * credited, so the order is marked {@code SETTLED_UNCREDITED} and an audit
 * alert is raised for an ADMIN to request the debit reversal from
 * BackOffice ({@code COIN_LEDGER_REVERSAL_REQUESTED}). The refund is never
 * automatic.
 */
public interface LifePurchaseRejectionService {

    /**
     * Marks the order of a rejected life credit, inside the caller's active
     * transaction. An unknown order, an order not {@code CONFIRMED}, or one
     * already marked is logged and left untouched.
     *
     * @param payload the rejection payload
     */
    void markUncredited(LifePurchaseRejectedPayloadDto payload);
}
