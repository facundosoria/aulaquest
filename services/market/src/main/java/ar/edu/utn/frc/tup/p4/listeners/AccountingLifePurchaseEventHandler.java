package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.LifeCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeMovementType;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.LifePurchaseRejectionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Transport-agnostic handler for Accounting's life-purchase outcomes on
 * {@code accounting.events} (US-6268 T04, US-7697 T08).
 *
 * <p>Handles {@code LIFE_PURCHASE_REJECTED} (charges without credit) and
 * {@code LIFE_CREDITED} (detecting partial or zero credit shortfalls).
 * The dedupe row in {@code processed_events} and domain outcomes commit in one
 * transaction, guaranteeing idempotency across redeliveries.</p>
 */
@Component
@RequiredArgsConstructor
public class AccountingLifePurchaseEventHandler {

    /**
     * Envelope {@code eventType} of a rejected life credit.
     */
    public static final String EVENT_TYPE_LIFE_PURCHASE_REJECTED = "LIFE_PURCHASE_REJECTED";

    /**
     * Envelope {@code eventType} of a credited life ledger event.
     */
    public static final String EVENT_TYPE_LIFE_CREDITED = "LIFE_CREDITED";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingLifePurchaseEventHandler.class);

    /**
     * Idempotent-consumption dedupe check.
     */
    private final ProcessedEventService processedEventService;

    /**
     * Seam marking the order charged but not credited.
     */
    private final LifePurchaseRejectionService lifePurchaseRejectionService;

    /**
     * Short-transaction boundary for the dedupe row plus domain marks.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Repository used to resolve orders by sourceReferenceId.
     */
    private final OrderRepository orderRepository;

    /**
     * Shared service marking administrative reviews and committed metrics.
     */
    private final PurchaseReviewService purchaseReviewService;

    /**
     * Handles one {@code LIFE_PURCHASE_REJECTED} envelope.
     *
     * @param envelope the parsed envelope
     */
    public void handle(EventEnvelope<LifePurchaseRejectedPayloadDto> envelope) {
        if (!EVENT_TYPE_LIFE_PURCHASE_REJECTED.equals(envelope.eventType()) || envelope.payload() == null) {
            LOGGER.warn("Ignoring life purchase event: eventId={}, eventType={}", envelope.eventId(),
                    envelope.eventType());
            return;
        }
        OrderEntity named = findOrder(envelope.payload().orderId()).orElse(null);
        UUID organizationId = named == null
                ? envelope.requireOrganizationId()
                : envelope.requireOrganizationId(named.getOrganizationId());
        transactionTemplate.executeWithoutResult(status -> {
            if (!processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())) {
                LOGGER.info("Duplicate life purchase event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }
            lifePurchaseRejectionService.markUncredited(envelope.payload());
        });
    }

    /**
     * Handles one {@code LIFE_CREDITED} envelope (US-7697 T08).
     *
     * <p>Correlates with the purchase order by {@code sourceReferenceId}.
     * If the credit was for {@code LIFE_PURCHASE_CREDIT} and awarded lives are
     * below the purchased quantity snapshot, marks the order for administrative
     * review with {@code LIFE_CREDIT_SHORTFALL}.</p>
     *
     * @param envelope the parsed envelope
     */
    public void handleLifeCredited(EventEnvelope<LifeCreditedPayloadDto> envelope) {
        if (!isValidEnvelope(envelope)) {
            return;
        }

        LifeCreditedPayloadDto payload = envelope.payload();
        if (!isEligiblePurchaseEvent(envelope, payload)) {
            return;
        }

        OrderEntity order = findAndValidateOrder(envelope, payload);
        if (order == null) {
            return;
        }

        processLifeCredit(envelope, payload, order.getOrganizationId(), order.getId());
    }

    private boolean isValidEnvelope(EventEnvelope<LifeCreditedPayloadDto> envelope) {
        if (envelope == null || !EVENT_TYPE_LIFE_CREDITED.equals(envelope.eventType())
                || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled event: envelope={}", envelope);
            return false;
        }
        return true;
    }

    private boolean isEligiblePurchaseEvent(EventEnvelope<LifeCreditedPayloadDto> envelope,
                                           LifeCreditedPayloadDto payload) {
        if (payload.movementType() != LifeMovementType.LIFE_PURCHASE_CREDIT) {
            LOGGER.debug("Ignoring LIFE_CREDITED for non-purchase movementType: "
                            + "eventId={}, movementType={}",
                    envelope.eventId(), payload.movementType());
            return false;
        }
        if (payload.sourceReferenceId() == null || payload.sourceReferenceId().isBlank()) {
            LOGGER.warn("Ignoring LIFE_CREDITED with missing sourceReferenceId: eventId={}",
                    envelope.eventId());
            return false;
        }
        return true;
    }

    private OrderEntity findAndValidateOrder(EventEnvelope<LifeCreditedPayloadDto> envelope,
                                             LifeCreditedPayloadDto payload) {
        OrderEntity order = findOrder(payload.sourceReferenceId()).orElse(null);
        if (order == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown or soft-deleted order for LIFE_CREDITED event: "
                            + "eventId={}, sourceReferenceId={}",
                    envelope.eventId(), payload.sourceReferenceId());
            return null;
        }
        envelope.requireOrganizationId(order.getOrganizationId());
        if (order.getItemType() != ItemType.LIFE) {
            LOGGER.warn("LIFE_CREDITED correlates to non-LIFE order, ignoring: "
                            + "orderId={}, itemType={}",
                    order.getId(), order.getItemType());
            return null;
        }
        if (!Objects.equals(order.getStudentId(), payload.studentId())
                || !Objects.equals(order.getCourseId(), payload.courseId())) {
            LOGGER.warn("LIFE_CREDITED does not match order's student/course: "
                            + "orderId={}, orderStudent={}, eventStudent={}, "
                            + "orderCourse={}, eventCourse={}",
                    order.getId(), order.getStudentId(), payload.studentId(),
                    order.getCourseId(), payload.courseId());
        }
        return order;
    }

    private void processLifeCredit(EventEnvelope<LifeCreditedPayloadDto> envelope,
                                   LifeCreditedPayloadDto payload,
                                   UUID organizationId,
                                   Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate LIFE_CREDITED event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }

            OrderEntity managedOrder = orderRepository.findByOrganizationIdAndIdAndDeletedFalse(organizationId, orderId)
                    .orElse(null);
            if (managedOrder == null || Boolean.TRUE.equals(managedOrder.getDeleted())) {
                LOGGER.warn("Order disappeared or soft-deleted: orderId={}", orderId);
                return;
            }

            evaluateCreditShortfall(managedOrder, payload);
        });
    }

    private void evaluateCreditShortfall(OrderEntity managedOrder,
                                         LifeCreditedPayloadDto payload) {
        Integer quantity = managedOrder.getQuantity();
        if (quantity == null) {
            LOGGER.warn("Order has null quantity (legacy order), skipping shortfall check: orderId={}",
                    managedOrder.getId());
            return;
        }

        int livesAwarded = payload.livesAwarded() != null ? payload.livesAwarded() : 0;
        if (livesAwarded >= quantity) {
            LOGGER.info("LIFE_CREDITED full credit verified: orderId={}, livesAwarded={}, quantity={}",
                    managedOrder.getId(), livesAwarded, quantity);
            return;
        }

        purchaseReviewService.markLifeCreditShortfall(managedOrder, livesAwarded, quantity);
    }

    /**
     * Resolves the order by {@code sourceReferenceId}.
     * Soft-deleted orders are excluded.
     *
     * @param sourceReferenceId external order identifier
     * @return the resolved active order, if any
     */
    private Optional<OrderEntity> findOrder(String sourceReferenceId) {
        if (sourceReferenceId == null || sourceReferenceId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = sourceReferenceId.trim();
        try {
            return orderRepository.findByOrderRef(UUID.fromString(trimmed))
                    .filter(order -> !Boolean.TRUE.equals(order.getDeleted()));
        } catch (IllegalArgumentException notUuid) {
            try {
                return orderRepository.findByIdAndDeletedFalse(Long.valueOf(trimmed));
            } catch (NumberFormatException notNumeric) {
                return Optional.empty();
            }
        }
    }
}
