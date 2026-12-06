package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditRefundService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Consumes Accounting's answers to {@code PURCHASE_REFUND_REQUESTED}
 * (tpi-market#375): {@code PURCHASE_REFUNDED} and
 * {@code PURCHASE_REFUND_REJECTED}. The order is found by
 * {@code correlation_id}, else by the hold; each answer is applied once
 * ({@code processed_events}), in one transaction with its dedupe row. An
 * answer about an unknown order is acked without a dedupe row, like the other
 * Accounting answers.
 */
@Component
@RequiredArgsConstructor
public class AccountingPurchaseRefundEventHandler {

    /** Event type of a done refund. */
    public static final String EVENT_TYPE_PURCHASE_REFUNDED = "PURCHASE_REFUNDED";

    /** Event type of a rejected refund. */
    public static final String EVENT_TYPE_PURCHASE_REFUND_REJECTED = "PURCHASE_REFUND_REJECTED";

    /** Event types this handler consumes. */
    private static final Set<String> CONSUMED = Set.of(EVENT_TYPE_PURCHASE_REFUNDED,
            EVENT_TYPE_PURCHASE_REFUND_REJECTED);

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingPurchaseRefundEventHandler.class);

    /** Dedupe of consumed events. */
    private final ProcessedEventService processedEventService;

    /** Refund domain logic. */
    private final AiCreditRefundService refundService;

    /** AI credit order persistence, to reload the order inside the transaction. */
    private final AiCreditOrderRepository repository;

    /** Programmatic transactions. */
    private final TransactionTemplate transactionTemplate;

    /**
     * Tells whether an event type is a refund answer.
     *
     * @param eventType envelope event type
     * @return {@code true} for {@code PURCHASE_REFUNDED} and {@code
     *        PURCHASE_REFUND_REJECTED}
     */
    public static boolean consumes(String eventType) {
        return eventType != null && CONSUMED.contains(eventType);
    }

    /**
     * Applies {@code PURCHASE_REFUNDED}.
     *
     * @param envelope the answer
     */
    public void handleRefunded(EventEnvelope<PurchaseRefundedPayloadDto> envelope) {
        if (envelope == null || !EVENT_TYPE_PURCHASE_REFUNDED.equals(envelope.eventType())
                || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled event: envelope={}", envelope);
            return;
        }
        PurchaseRefundedPayloadDto payload = envelope.payload();
        apply(envelope, payload.correlationId(), payload.orderId(), payload.holdId(),
                order -> refundService.applyRefunded(order, payload));
    }

    /**
     * Applies {@code PURCHASE_REFUND_REJECTED}.
     *
     * @param envelope the answer
     */
    public void handleRejected(EventEnvelope<PurchaseRefundRejectedPayloadDto> envelope) {
        if (envelope == null || !EVENT_TYPE_PURCHASE_REFUND_REJECTED.equals(envelope.eventType())
                || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled event: envelope={}", envelope);
            return;
        }
        PurchaseRefundRejectedPayloadDto payload = envelope.payload();
        apply(envelope, payload.correlationId(), payload.orderId(), payload.holdId(),
                order -> refundService.applyRejected(order, payload));
    }

    /**
     * Resolves the order, checks the tenant, dedupes and applies the answer.
     *
     * @param envelope the answer
     * @param correlationId answer's correlation id
     * @param orderId answer's hold order id
     * @param holdId answer's hold id
     * @param effect what to do with the managed order
     */
    private void apply(EventEnvelope<?> envelope, String correlationId, String orderId, String holdId,
                       Consumer<AiCreditOrderEntity> effect) {
        AiCreditOrderEntity order = refundService.resolveAnswer(correlationId, orderId, holdId).orElse(null);
        if (order == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown correlationId/hold for {}, acking with no dedupe row: eventId={}, "
                    + "correlationId={}, orderId={}", envelope.eventType(), envelope.eventId(), correlationId,
                    orderId);
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(order.getOrganizationId());
        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate {} event, no-op: eventId={}, organizationId={}", envelope.eventType(),
                        envelope.eventId(), organizationId);
                return;
            }
            AiCreditOrderEntity managed = repository.findById(order.getId()).orElse(null);
            if (managed == null) {
                LOGGER.warn("AI credit order vanished before {} could be applied: id={}", envelope.eventType(),
                        order.getId());
                return;
            }
            effect.accept(managed);
        });
    }
}
