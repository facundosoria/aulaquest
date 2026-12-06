package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditCharge;

/** Test access to the package-private charge helper of the order confirmation. */
public final class OrderConfirmationChargeAccess {

    private OrderConfirmationChargeAccess() {
    }

    /**
     * Delegates to {@code OrderConfirmationServiceImpl.chargeOf}.
     *
     * @param order the confirmed order
     * @param confirmed Accounting's confirmed answer
     * @return the charge, or {@code null}
     */
    public static AiCreditCharge chargeOf(OrderEntity order, BankHoldConfirmResultDto.Confirmed confirmed) {
        return OrderConfirmationServiceImpl.chargeOf(order, confirmed);
    }
}
