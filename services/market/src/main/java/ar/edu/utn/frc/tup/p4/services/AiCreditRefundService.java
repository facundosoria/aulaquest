package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditClosureEvidence;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundOutcome;

import java.util.Optional;
import java.util.UUID;

/**
 * Refund of a charged AI credits order that LLM closed without delivering
 * ({@code PURCHASE_REFUND_REQUESTED}, tpi-market#375, tpi-accounting#467).
 */
public interface AiCreditRefundService {

    /**
     * Asks Accounting to give back the coins of an order LLM closed for good
     * without delivering. <strong>Call it only with LLM's confirmation of that
     * closure</strong> (tpi-llm#434): a refund before it lets a late delivery
     * leave the student with both the coins and the credits. A
     * {@code FAILED} delivery is not enough by itself.
     *
     * <p>Stores the closure evidence, stops any pending delivery and writes the
     * command in the same transaction. Idempotent: an order already
     * requested or refunded writes nothing.</p>
     *
     * @param llmOrderId LLM order id of the AI credit order
     * @param evidence what LLM answered when it closed the order
     * @return what was done
     */
    AiCreditRefundOutcome requestRefund(UUID llmOrderId, AiCreditClosureEvidence evidence);

    /**
     * Sends again, with a new {@code event_id}, every refund request left
     * unanswered longer than {@code market.ai-credits.refund.reply-timeout}.
     * Accounting refunds an order once whatever the {@code event_id}, so a
     * resend never refunds twice. Does nothing while the refund flag is off.
     *
     * @return number of requests sent again
     */
    int resendUnanswered();

    /**
     * Finds the order an Accounting answer is about: by its
     * {@code correlation_id} (the last request's {@code event_id}), else by
     * the hold's {@code order_id} and {@code hold_id}.
     *
     * @param correlationId answer's correlation id
     * @param orderId answer's hold {@code order_id}
     * @param holdId answer's hold id
     * @return the order, when known
     */
    Optional<AiCreditOrderEntity> resolveAnswer(String correlationId, String orderId, String holdId);

    /**
     * Applies {@code PURCHASE_REFUNDED} inside the caller's transaction. The
     * coins are back whatever the order's state, so it always ends
     * {@code REFUNDED}; a repeated answer changes nothing.
     *
     * @param order the order the answer is about, managed
     * @param payload the answer
     */
    void applyRefunded(AiCreditOrderEntity order, PurchaseRefundedPayloadDto payload);

    /**
     * Applies {@code PURCHASE_REFUND_REJECTED} inside the caller's
     * transaction, only while a request is waiting: a refunded order stays
     * refunded. The order is left for manual review.
     *
     * @param order the order the answer is about, managed
     * @param payload the answer
     */
    void applyRejected(AiCreditOrderEntity order, PurchaseRefundRejectedPayloadDto payload);
}
