package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditFailedEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mock-transport {@code @Primary} decorator over {@link OrderEventPublisher}
 * (US-138 T07, design KD15, KD2; US-5193 T06). Always writes the same outbox
 * row {@link OutboxOrderEventPublisher} would (KD1), then hands delivery to
 * {@link LoopbackDispatcher}: after commit, off the request thread, the row
 * is marked {@code processed} and logged with {@code [MOCK]} prefix. For
 * {@code ITEM_CONFIRMED}, simulates Accounting's {@code ITEM_CREDITED} reply
 * routed back to {@link AccountingItemCreditedEventHandler}, or a failure for
 * the reserved student ids.
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockOrderEventPublisher implements OrderEventPublisher {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockOrderEventPublisher.class);

    /**
     * Producing service identifier for synthetic Accounting replies.
     */
    private static final String ACCOUNTING_PRODUCER = "accounting-service";

    /**
     * Outbound event type for an item confirmation request.
     */
    private static final String EVENT_TYPE_ITEM_CONFIRMED = "ITEM_CONFIRMED";

    /**
     * Student ID reserved for simulating an Accounting item credit timeout.
     */
    public static final String ITEM_CREDIT_TIMEOUT_STUDENT_ID = "00000000-0000-4000-a000-000000000021";

    /**
     * Student ID reserved for simulating an Accounting item credit failure.
     */
    public static final String ITEM_CREDIT_FAILED_STUDENT_ID = "00000000-0000-4000-a000-000000000022";

    /**
     * Student ID reserved for simulating a transient Accounting failure
     * (tpi-market#427): the first {@code ITEM_CONFIRMED} of each order is
     * answered with {@code TECHNICAL_FAILURE}, every resend with
     * {@code ITEM_CREDITED}.
     */
    public static final String ITEM_CREDIT_TECHNICAL_FAILURE_STUDENT_ID = "00000000-0000-4000-a000-000000000023";

    /**
     * Reason of the simulated transient failure.
     */
    private static final String TECHNICAL_FAILURE_REASON = "TECHNICAL_FAILURE";

    /**
     * Orders answered with the simulated {@code TECHNICAL_FAILURE} and not
     * resent yet. The resend removes its order, so the set only holds the
     * orders with a resend pending.
     */
    private final Set<String> technicalFailureAnswered = ConcurrentHashMap.newKeySet();

    /**
     * Delegate performing the actual outbox write (KD15).
     */
    private final OutboxOrderEventPublisher outboxOrderEventPublisher;

    /**
     * Dispatcher handing post-commit delivery to loopback executor (KD2).
     */
    private final LoopbackDispatcher loopbackDispatcher;

    /**
     * Repository used to mark the delivered row processed.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Programmatic transaction boundary for marking the row processed.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Seam receiving the simulated {@code ITEM_CREDITED} reply.
     */
    private final AccountingItemCreditedEventHandler accountingItemCreditedEventHandler;

    /**
     * Seam receiving the simulated {@code ITEM_CREDIT_FAILED} reply.
     */
    private final AccountingItemCreditFailedEventHandler accountingItemCreditFailedEventHandler;

    /**
     * Builds the publisher with collaborators and reply event handlers.
     *
     * @param delegatePublisher delegate performing outbox write
     * @param dispatcher dispatcher for post-commit delivery
     * @param repository repository used to mark row processed
     * @param txTemplate short-transaction boundary
     * @param itemCreditedHandler handler applying simulated credit reply
     * @param itemCreditFailedHandler handler applying simulated credit failure
     */
    @Autowired
    public MockOrderEventPublisher(OutboxOrderEventPublisher delegatePublisher,
            LoopbackDispatcher dispatcher, OutboxEventRepository repository,
            TransactionTemplate txTemplate,
            @Lazy AccountingItemCreditedEventHandler itemCreditedHandler,
            @Lazy AccountingItemCreditFailedEventHandler itemCreditFailedHandler) {
        this.outboxOrderEventPublisher = delegatePublisher;
        this.loopbackDispatcher = dispatcher;
        this.outboxEventRepository = repository;
        this.transactionTemplate = txTemplate;
        this.accountingItemCreditedEventHandler = itemCreditedHandler;
        this.accountingItemCreditFailedEventHandler = itemCreditFailedHandler;
    }

    /**
     * Test-convenience constructor omitting reply event handlers.
     *
     * @param delegatePublisher delegate performing outbox write
     * @param dispatcher dispatcher for post-commit delivery
     * @param repository repository used to mark row processed
     * @param txTemplate short-transaction boundary
     */
    public MockOrderEventPublisher(OutboxOrderEventPublisher delegatePublisher,
            LoopbackDispatcher dispatcher, OutboxEventRepository repository,
            TransactionTemplate txTemplate) {
        this(delegatePublisher, dispatcher, repository, txTemplate, null, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void publishForOrder(String topic, UUID organizationId, EventEnvelope<?> envelope) {
        outboxOrderEventPublisher.publishForOrder(topic, organizationId, envelope);
        deliverAfterCommit(topic, envelope, organizationId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Delivered like an order's event, so a goal contributor's
     * {@code ITEM_CONFIRMED} also gets its simulated reply (US-9474 T03).</p>
     */
    @Override
    public void publish(String topic, SagaRouting routing, EventEnvelope<?> envelope) {
        outboxOrderEventPublisher.publish(topic, routing, envelope);
        deliverAfterCommit(topic, envelope, routing.organizationId());
    }

    /**
     * Hands the row just written to the loopback executor, after commit.
     *
     * @param topic destination topic, for logging only
     * @param envelope the written envelope
     * @param organizationId organization of the outbox row
     */
    private void deliverAfterCommit(String topic, EventEnvelope<?> envelope, UUID organizationId) {
        UUID rowId = envelope.eventId();
        loopbackDispatcher.afterCommit(() -> deliver(rowId, topic, envelope, organizationId));
    }

    /**
     * Runs on the loopback executor, strictly after commit: logs the
     * {@code [MOCK]} delivery, then marks the row processed in its own
     * short transaction, and simulates Accounting reply for ITEM_CONFIRMED.
     *
     * @param rowId identifier of the outbox row just committed
     * @param topic destination topic, for logging only
     * @param envelope the delivered envelope, for logging only
     * @param organizationId organization of the outbox row
     */
    private void deliver(UUID rowId, String topic, EventEnvelope<?> envelope, UUID organizationId) {
        LOGGER.info("[MOCK] Publishing event: topic={}, envelope={}", topic, envelope);
        transactionTemplate.executeWithoutResult(status ->
                outboxEventRepository.findById(rowId).ifPresent(row -> {
                    row.setProcessed(true);
                    row.setProcessedAt(Instant.now());
                    outboxEventRepository.save(row);
        }));
        if (EVENT_TYPE_ITEM_CONFIRMED.equals(envelope.eventType())) {
            deliverAccountingReply(envelope.payload(), organizationId);
        }
    }

    /**
     * Dispatches simulated Accounting replies for ITEM_CONFIRMED events.
     *
     * @param rawPayload domain payload of the outbound ITEM_CONFIRMED event
     * @param organizationId organization of the corresponding outbox row
     */
    private void deliverAccountingReply(Object rawPayload, UUID organizationId) {
        if (!(rawPayload instanceof ItemConfirmedPayloadDto itemConfirmed)) {
            return;
        }
        if (ITEM_CREDIT_TIMEOUT_STUDENT_ID.equalsIgnoreCase(itemConfirmed.studentId())) {
            LOGGER.warn("[MOCK] Accounting ITEM_CREDITED timeout simulated for orderId={}",
                    itemConfirmed.orderId());
            return;
        }
        if (ITEM_CREDIT_FAILED_STUDENT_ID.equalsIgnoreCase(itemConfirmed.studentId())) {
            deliverItemCreditFailedReply(itemConfirmed, organizationId, "INSUFFICIENT_INVENTORY");
            return;
        }
        if (ITEM_CREDIT_TECHNICAL_FAILURE_STUDENT_ID.equalsIgnoreCase(itemConfirmed.studentId())
                && !technicalFailureAnswered.remove(itemConfirmed.orderId())) {
            technicalFailureAnswered.add(itemConfirmed.orderId());
            deliverItemCreditFailedReply(itemConfirmed, organizationId, TECHNICAL_FAILURE_REASON);
            return;
        }
        deliverItemCreditedReply(itemConfirmed, organizationId);
    }

    /**
     * Simulates Accounting failing the item credit.
     *
     * @param itemConfirmed domain payload of the outbound ITEM_CONFIRMED event
     * @param organizationId organization of the corresponding outbox row
     * @param reason simulated failure reason
     */
    private void deliverItemCreditFailedReply(ItemConfirmedPayloadDto itemConfirmed, UUID organizationId,
            String reason) {
        if (accountingItemCreditFailedEventHandler == null) {
            return;
        }
        ItemCreditFailedPayloadDto replyPayload = new ItemCreditFailedPayloadDto(
                itemConfirmed.studentId(),
                itemConfirmed.courseId(),
                itemConfirmed.orderId(),
                reason,
                "Simulated mock credit failure");
        EventEnvelope<ItemCreditFailedPayloadDto> replyEnvelope =
                EventEnvelope.of(AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED,
                        ACCOUNTING_PRODUCER, replyPayload).withOrganization(organizationId);
        LOGGER.info("[MOCK] Item credit failed by Accounting: orderId={}, reason={}", itemConfirmed.orderId(), reason);
        accountingItemCreditFailedEventHandler.handle(replyEnvelope);
    }

    /**
     * Simulates Accounting crediting the item in response to ITEM_CONFIRMED.
     *
     * @param itemConfirmed domain payload of the outbound ITEM_CONFIRMED event
     * @param organizationId organization of the corresponding outbox row
     */
    private void deliverItemCreditedReply(ItemConfirmedPayloadDto itemConfirmed, UUID organizationId) {
        if (accountingItemCreditedEventHandler == null) {
            return;
        }
        String itemInstanceId = "item-mock-" + UUID.randomUUID();
        ItemCreditedPayloadDto replyPayload = new ItemCreditedPayloadDto(
                itemConfirmed.studentId(),
                itemConfirmed.courseId(),
                itemInstanceId,
                itemConfirmed.itemName(),
                itemConfirmed.itemType(),
                itemConfirmed.orderId());
        EventEnvelope<ItemCreditedPayloadDto> replyEnvelope =
                EventEnvelope.of(AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED,
                        ACCOUNTING_PRODUCER, replyPayload).withOrganization(organizationId);
        LOGGER.info("[MOCK] Item credited by Accounting: orderId={}, itemInstanceId={}",
                itemConfirmed.orderId(), itemInstanceId);
        accountingItemCreditedEventHandler.handle(replyEnvelope);
    }
}
