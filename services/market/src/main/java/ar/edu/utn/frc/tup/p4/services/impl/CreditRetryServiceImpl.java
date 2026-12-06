package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.CreditRetryProperties;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OrderCreditRetryEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderCreditRetryRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.CreditRetryService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Implementation of {@link CreditRetryService} (tpi-market#427).
 *
 * <p>A resend copies the payload of the order's original outbox row for the
 * command, so Accounting receives exactly what it received the first time,
 * inside a new envelope: new {@code event_id} and timestamp. Accounting
 * derives its answer id from the incoming one, so reusing the old id would
 * have the answer discarded. The resend goes through
 * {@link OrderEventPublisher}, the same port as the original command.</p>
 *
 * <p>Resending is safe: Accounting credits an order's lives once and keeps
 * one item instance per order and account, and a revoked order is answered
 * with {@code ORDER_REVOKED}.</p>
 */
@Service
@RequiredArgsConstructor
public class CreditRetryServiceImpl implements CreditRetryService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CreditRetryServiceImpl.class);

    /** Resend records. */
    private final OrderCreditRetryRepository retryRepository;

    /** Orders. */
    private final OrderRepository orderRepository;

    /** Outbox rows, where the original command is read from. */
    private final OutboxEventRepository outboxEventRepository;

    /** Port the resend is written through. */
    private final OrderEventPublisher orderEventPublisher;

    /** Producer of the resent envelope. */
    private final MessagingProperties messagingProperties;

    /** Resend policy. */
    private final CreditRetryProperties properties;

    /** Confirmation deadline of a purchase still waiting for its item. */
    private final ConfirmationDeadlinePolicy deadlinePolicy;

    /** Alert counters of a life purchase charged but not credited. */
    private final LifePurchaseMetrics lifePurchaseMetrics;

    /** Resend counters. */
    private final CreditRetryMetrics creditRetryMetrics;

    /** Reads the original outbox payload. */
    private final ObjectMapper objectMapper;

    /** Transaction boundary of each resend. */
    private final TransactionTemplate transactionTemplate;

    /** Application clock. */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean scheduleResend(OrderEntity order, CreditRetryKind kind) {
        LocalDateTime now = LocalDateTime.now(clock);
        OrderCreditRetryEntity retry = retryRepository.findById(order.getId())
                .orElseGet(() -> OrderCreditRetryEntity.start(order, kind, now));
        List<Duration> delays = properties.delaysFor(kind);
        if (!retry.scheduleNext(delays, now)) {
            creditRetryMetrics.recordExhausted(kind);
            LOGGER.warn("Credit resends exhausted after TECHNICAL_FAILURE: orderId={}, kind={}, resends={}",
                    order.getId(), kind, retry.getResends());
            return false;
        }
        retryRepository.save(retry);
        creditRetryMetrics.recordScheduled(kind);
        LOGGER.warn("Accounting answered TECHNICAL_FAILURE, credit resend scheduled: orderId={}, kind={}, "
                + "resends={}, nextResendAt={}", order.getId(), kind, retry.getResends(), retry.getNextResendAt());
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void resendDue() {
        List<OrderCreditRetryEntity> due = retryRepository
                .findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(LocalDateTime.now(clock),
                        Limit.of(properties.getBatchSize()));
        for (OrderCreditRetryEntity retry : due) {
            try {
                transactionTemplate.executeWithoutResult(status -> resendOne(retry.getOrderId()));
            } catch (RuntimeException ex) {
                LOGGER.warn("Credit resend of orderId={} failed, retried on the next tick: {}", retry.getOrderId(),
                        ex.getMessage(), ex);
            }
        }
    }

    /**
     * Writes one due resend, after checking again that it is due and that the
     * order still waits for the credit.
     *
     * @param orderId order whose credit command is resent
     */
    private void resendOne(Long orderId) {
        LocalDateTime now = LocalDateTime.now(clock);
        OrderCreditRetryEntity retry = retryRepository.findById(orderId).orElse(null);
        if (retry == null || !retry.isDue(now)) {
            return;
        }
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null || !stillWaitsForCredit(order, retry.getKind())) {
            LOGGER.info("Credit resend dropped, the order no longer waits for it: orderId={}, kind={}, status={}",
                    orderId, retry.getKind(), order == null ? null : order.getStatus());
            retry.close(now);
            return;
        }
        Optional<OutboxEventEntity> original = originalCommand(orderId, retry.getKind());
        Optional<Object> payload = original.flatMap(row -> payloadOf(row, retry.getKind(), orderId));
        if (payload.isEmpty()) {
            noOriginalCommand(order, retry, now);
            return;
        }
        EventEnvelope<Object> envelope = EventEnvelope.of(retry.getKind().eventType(),
                messagingProperties.getProducer(), payload.get());
        orderEventPublisher.publishForOrder(original.get().getTopic(), order.getOrganizationId(), envelope);
        retry.markResent(now);
        CreditRetryKind kind = retry.getKind();
        creditRetryMetrics.recordResent(kind);
        LOGGER.info("Credit command resent: orderId={}, kind={}, resend={}, eventId={}, originalEventId={}",
                orderId, kind, retry.getResends(), envelope.eventId(), original.get().getId());
    }

    /**
     * Tells whether the order still waits for the credit the resend asks for.
     * A purchase past its confirmation deadline is left to the deadline job,
     * which rolls it back.
     *
     * @param order the order
     * @param kind credit command kind
     * @return {@code true} when the resend still applies
     */
    private boolean stillWaitsForCredit(OrderEntity order, CreditRetryKind kind) {
        if (kind == CreditRetryKind.LIFE) {
            return order.getStatus() == OrderStatus.CONFIRMED && !order.isSettledUncredited();
        }
        return order.getStatus() == OrderStatus.ITEM_PROVISION_REQUESTED
                && !deadlinePolicy.isPastConfirmationDeadline(order);
    }

    /**
     * Finds the order's first outbox row for the command: the original one,
     * never an earlier resend.
     *
     * @param orderId the order
     * @param kind credit command kind
     * @return the original row, if any
     */
    private Optional<OutboxEventEntity> originalCommand(Long orderId, CreditRetryKind kind) {
        return outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                        OutboxEventEntity.AGGREGATE_ORDER, orderId, kind.eventType()).stream()
                .min(Comparator.comparing(OutboxEventEntity::getCreatedAt));
    }

    /**
     * Without a readable original command there is nothing to resend. A life
     * purchase is already charged, so it is marked charged but not credited
     * with the alert of every such order and counted as exhausted, like one
     * whose resends ran out; a purchase waiting for its item is
     * left to the deadline job, which rolls it back.
     *
     * @param order the order
     * @param retry its resend record
     * @param now current moment
     */
    private void noOriginalCommand(OrderEntity order, OrderCreditRetryEntity retry, LocalDateTime now) {
        retry.close(now);
        if (retry.getKind() == CreditRetryKind.LIFE) {
            order.markSettledUncredited(LifeCreditRejectionReason.TECHNICAL_FAILURE);
            lifePurchaseMetrics.recordUncredited(LifeCreditRejectionReason.TECHNICAL_FAILURE);
            creditRetryMetrics.recordExhausted(CreditRetryKind.LIFE);
        }
        Long orderId = order.getId();
        CreditRetryKind kind = retry.getKind();
        LifePurchaseMetrics.runAfterCommit(() -> LOGGER.error("AUDIT credit resend impossible, no original {} "
                + "in the outbox; manual review required: orderId={}, kind={}", kind.eventType(), orderId, kind));
    }

    /**
     * Rebuilds the typed payload of the original command, so the resend goes
     * through the same port and carries the order id it routes by.
     *
     * @param original the original outbox row
     * @param kind credit command kind
     * @param orderId internal order id, the routing aggregate
     * @return the payload, identical on the wire to the original one, or empty
     *     when the stored row cannot be read back
     */
    private Optional<Object> payloadOf(OutboxEventEntity original, CreditRetryKind kind, Long orderId) {
        try {
            JsonNode payload = objectMapper.readTree(original.getPayload()).path("payload");
            if (kind == CreditRetryKind.LIFE) {
                JsonNode quantity = payload.path("quantity");
                if (!quantity.isInt()) {
                    return Optional.empty();
                }
                return Optional.of(new LifePurchaseConfirmedPayloadDto(payload.path("student_id").asText(null),
                        payload.path("course_id").asText(null), payload.path("order_id").asText(null),
                        quantity.asInt(), orderId));
            }
            return Optional.of(objectMapper.treeToValue(payload, ItemConfirmedPayloadDto.class).toBuilder()
                    .aggregateOrderId(orderId).build());
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            LOGGER.error("Original {} of orderId={} cannot be read back: {}", kind.eventType(), orderId,
                    ex.getMessage());
            return Optional.empty();
        }
    }
}
