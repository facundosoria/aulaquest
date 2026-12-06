package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokeFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.SagaCorrelationService;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

/**
 * Transport-agnostic handler for Accounting/Inventario revocation reply events
 * ({@code ITEM_REVOKED} and {@code ITEM_REVOKE_FAILED}) on
 * {@code accounting.events} (US-7697 T05).
 *
 * <p>Shared by {@link AccountingHoldKafkaListener} and the mock loopback in
 * {@link ar.edu.utn.frc.tup.p4.clients.impl.MockItemRevokeClient}.
 * Correlates by {@code correlationId} first, falling back to {@code orderId}.
 * The dedupe row in {@code processed_events} and administrative review marks
 * commit in one transaction.</p>
 */
@Component
@RequiredArgsConstructor
public class AccountingItemRevocationEventHandler {

    /**
     * Envelope {@code eventType} for an item revoked.
     */
    public static final String EVENT_TYPE_ITEM_REVOKED = "ITEM_REVOKED";

    /**
     * Envelope {@code eventType} for an item revocation failure.
     */
    public static final String EVENT_TYPE_ITEM_REVOKE_FAILED = "ITEM_REVOKE_FAILED";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingItemRevocationEventHandler.class);

    /**
     * Idempotent-consumption dedupe check.
     */
    private final ProcessedEventService processedEventService;

    /**
     * Correlation service resolving outbox command eventId to orderId.
     */
    private final SagaCorrelationService sagaCorrelationService;

    /**
     * Repository used to resolve orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Administrative review escalation service.
     */
    private final PurchaseReviewService purchaseReviewService;

    /**
     * Short-transaction boundary for dedupe row plus order updates.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Handles one {@code ITEM_REVOKED} reply envelope.
     *
     * @param envelope the parsed envelope
     */
    public void handleItemRevoked(EventEnvelope<ItemRevokedPayloadDto> envelope) {
        if (envelope == null || !EVENT_TYPE_ITEM_REVOKED.equals(envelope.eventType())
                || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled event: envelope={}", envelope);
            return;
        }

        ItemRevokedPayloadDto payload = envelope.payload();
        OrderEntity order = resolveOrder(payload.correlationId(), payload.orderId()).orElse(null);
        if (order == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown correlationId/orderId for ITEM_REVOKED event, acking with no dedupe row: "
                            + "eventId={}, correlationId={}, orderId={}",
                    envelope.eventId(), payload.correlationId(), payload.orderId());
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(order.getOrganizationId());

        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate ITEM_REVOKED event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }

            if (payload.revokedItemCount() == 0) {
                LOGGER.info("[IDEMPOTENT] ITEM_REVOKED with zero items revoked for orderId={}, orderRef={}",
                        order.getId(), order.getOrderRef());
            } else {
                LOGGER.info("ITEM_REVOKED recorded for orderId={}, orderRef={}, revokedItemCount={}",
                        order.getId(), order.getOrderRef(), payload.revokedItemCount());
            }
        });
    }

    /**
     * Handles one {@code ITEM_REVOKE_FAILED} reply envelope.
     *
     * @param envelope the parsed envelope
     */
    public void handleItemRevokeFailed(EventEnvelope<ItemRevokeFailedPayloadDto> envelope) {
        if (envelope == null || !EVENT_TYPE_ITEM_REVOKE_FAILED.equals(envelope.eventType())
                || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled event: envelope={}", envelope);
            return;
        }

        ItemRevokeFailedPayloadDto payload = envelope.payload();
        OrderEntity order = resolveOrder(payload.correlationId(), payload.orderId()).orElse(null);
        if (order == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown correlationId/orderId for ITEM_REVOKE_FAILED event, acking with no dedupe row: "
                            + "eventId={}, correlationId={}, orderId={}",
                    envelope.eventId(), payload.correlationId(), payload.orderId());
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(order.getOrganizationId());

        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate ITEM_REVOKE_FAILED event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }

            OrderEntity managed = orderRepository.findByOrganizationIdAndIdAndDeletedFalse(organizationId, order.getId())
                    .orElse(null);
            if (managed == null) {
                LOGGER.warn("Order vanished before ITEM_REVOKE_FAILED could be applied: orderId={}",
                        order.getId());
                return;
            }
            purchaseReviewService.markRevokeFailed(managed, payload.reason());
        });
    }

    /**
     * Resolves the order by {@code correlationId} first, falling back to
     * {@code orderId} (canonical {@code orderRef} UUID).
     *
     * @param correlationId optional command event identifier
     * @param orderId optional canonical orderRef UUID
     * @return the resolved active order, if found
     */
    private Optional<OrderEntity> resolveOrder(String correlationId, String orderId) {
        Optional<OrderEntity> fromCorrelation = resolveByCorrelationId(correlationId);
        if (fromCorrelation.isPresent()) {
            return fromCorrelation;
        }
        return resolveByOrderId(orderId);
    }

    /**
     * Resolves the order by correlationId matching an outbox command row.
     * Only an {@code ORDER} row resolves: the id of any other aggregate,
     * such as a goal contribution (US-9472), is not an order id.
     *
     * @param correlationId command event identifier
     * @return resolved order entity, if present
     */
    private Optional<OrderEntity> resolveByCorrelationId(String correlationId) {
        if (correlationId == null || correlationId.isBlank()) {
            return Optional.empty();
        }
        SagaCorrelationService.Correlation correlation = sagaCorrelationService.resolve(correlationId.trim());
        if (correlation == null || correlation.aggregateId() == null
                || !OutboxEventEntity.AGGREGATE_ORDER.equals(correlation.aggregateType())) {
            return Optional.empty();
        }
        return orderRepository.findByIdAndDeletedFalse(correlation.aggregateId());
    }

    /**
     * Resolves the order by its canonical {@code orderRef} UUID. The payload
     * DTOs only admit canonical UUIDs, so there is no numeric-id fallback.
     *
     * @param orderId canonical external order UUID
     * @return resolved order entity, if present
     */
    private Optional<OrderEntity> resolveByOrderId(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            return Optional.empty();
        }
        return orderRepository.findByOrderRef(UUID.fromString(orderId.trim()))
                .filter(order -> !Boolean.TRUE.equals(order.getDeleted()));
    }
}
