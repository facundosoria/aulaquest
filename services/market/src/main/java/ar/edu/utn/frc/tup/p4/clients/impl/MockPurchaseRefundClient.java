package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.PurchaseRefundClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.listeners.AccountingPurchaseRefundEventHandler;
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
import java.util.UUID;

/**
 * Mock transport of {@code PURCHASE_REFUND_REQUESTED} (tpi-market#375): writes
 * the outbox row like the real client, marks it delivered after commit and
 * plays Accounting's answer on the loopback thread, as
 * {@link MockItemRevokeClient} does for revocations.
 *
 * <ul>
 *   <li>{@link #REFUND_REJECTED_STUDENT_ID}: {@code PURCHASE_REFUND_REJECTED}
 *   with {@code ACCOUNT_INACTIVE}.</li>
 *   <li>{@link #REFUND_TIMEOUT_STUDENT_ID}: no answer.</li>
 *   <li>Anyone else: {@code PURCHASE_REFUNDED}.</li>
 * </ul>
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockPurchaseRefundClient implements PurchaseRefundClient {

    /** Student whose refund the mock rejects with {@code ACCOUNT_INACTIVE}. */
    public static final String REFUND_REJECTED_STUDENT_ID = "00000000-0000-4000-a000-000000000041";

    /** Student whose refund the mock never answers. */
    public static final String REFUND_TIMEOUT_STUDENT_ID = "00000000-0000-4000-a000-000000000042";

    /** Reason of the simulated rejection. */
    public static final String SIMULATED_REJECTION_REASON = "ACCOUNT_INACTIVE";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockPurchaseRefundClient.class);

    /** Producer of the simulated answers. */
    private static final String ACCOUNTING_PRODUCER = "accounting-service";

    /** Real outbox client, so the row is the same one Kafka would carry. */
    private final OutboxPurchaseRefundClient delegate;

    /** After-commit loopback executor. */
    private final LoopbackDispatcher dispatcher;

    /** Outbox rows, to mark the simulated delivery. */
    private final OutboxEventRepository repository;

    /** Programmatic transactions. */
    private final TransactionTemplate transaction;

    /** Handler of the answers; {@code null} plays no answer. */
    private final AccountingPurchaseRefundEventHandler handler;

    /**
     * Builds the mock client.
     *
     * @param delegateClient real outbox client
     * @param loopbackDispatcher after-commit loopback executor
     * @param outboxRepository outbox rows
     * @param txTemplate programmatic transactions
     * @param refundHandler handler of the answers
     */
    @Autowired
    public MockPurchaseRefundClient(OutboxPurchaseRefundClient delegateClient,
            LoopbackDispatcher loopbackDispatcher,
            OutboxEventRepository outboxRepository,
            TransactionTemplate txTemplate,
            @Lazy AccountingPurchaseRefundEventHandler refundHandler) {
        this.delegate = delegateClient;
        this.dispatcher = loopbackDispatcher;
        this.repository = outboxRepository;
        this.transaction = txTemplate;
        this.handler = refundHandler;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestRefund(UUID organizationId, Long aiCreditOrderId, PurchaseRefundRequestedPayloadDto request,
                              UUID eventId) {
        UUID rowId = delegate.append(organizationId, aiCreditOrderId, request, eventId);
        dispatcher.afterCommit(() -> deliver(rowId, organizationId, request));
    }

    /**
     * Marks the row delivered and plays the answer.
     *
     * @param rowId outbox row id, the command's event id
     * @param organizationId tenant of the order
     * @param request the command
     */
    private void deliver(UUID rowId, UUID organizationId, PurchaseRefundRequestedPayloadDto request) {
        transaction.executeWithoutResult(status -> repository.findById(rowId).ifPresent(row -> {
            row.setProcessed(true);
            row.setProcessedAt(Instant.now());
            repository.save(row);
        }));
        LOGGER.info("[MOCK] PURCHASE_REFUND_REQUESTED delivery simulated: eventId={}, orderId={}",
                rowId, request.orderId());
        if (handler == null || REFUND_TIMEOUT_STUDENT_ID.equalsIgnoreCase(request.studentId())) {
            LOGGER.warn("[MOCK] Accounting refund answer not played for orderId={}", request.orderId());
            return;
        }
        if (REFUND_REJECTED_STUDENT_ID.equalsIgnoreCase(request.studentId())) {
            handler.handleRejected(EventEnvelope.of(
                    AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUND_REJECTED, ACCOUNTING_PRODUCER,
                    new PurchaseRefundRejectedPayloadDto(rowId.toString(), request.orderId(), request.holdId(),
                            SIMULATED_REJECTION_REASON)).withOrganization(organizationId));
            return;
        }
        handler.handleRefunded(EventEnvelope.of(AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUNDED,
                ACCOUNTING_PRODUCER, new PurchaseRefundedPayloadDto(rowId.toString(), request.orderId(),
                        request.holdId(), request.studentId(), request.courseId(), request.amount(),
                        UUID.randomUUID().toString(), UUID.randomUUID().toString())).withOrganization(organizationId));
    }
}
