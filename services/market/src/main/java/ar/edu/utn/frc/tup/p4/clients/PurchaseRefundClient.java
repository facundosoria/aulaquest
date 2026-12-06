package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRequestedPayloadDto;

import java.util.UUID;

/**
 * Sends {@code PURCHASE_REFUND_REQUESTED} to Accounting (tpi-market#375).
 * Must run inside the transaction that records the request, so the command
 * and the order's {@code REQUESTED} state commit together.
 */
public interface PurchaseRefundClient {

    /**
     * Writes the refund command.
     *
     * @param organizationId tenant of the order
     * @param aiCreditOrderId internal id of the AI credit order, the outbox
     *        aggregate
     * @param request validated command payload
     * @param eventId {@code event_id} of the command, kept by the caller to
     *        match the answer
     */
    void requestRefund(UUID organizationId, Long aiCreditOrderId, PurchaseRefundRequestedPayloadDto request,
                       UUID eventId);
}
