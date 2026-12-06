package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.ItemRevokeClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokeFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemRevocationEventHandler;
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
 * Mock-only delivery of the durable revocation request.
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockItemRevokeClient implements ItemRevokeClient {

    /**
     * Logger for explicitly simulated delivery.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockItemRevokeClient.class);

    /**
     * Producing service identifier for synthetic Accounting replies.
     */
    private static final String ACCOUNTING_PRODUCER = "accounting-service";

    /**
     * Student ID reserved for simulating an Accounting revocation timeout.
     */
    public static final String ITEM_REVOKE_TIMEOUT_STUDENT_ID = "00000000-0000-4000-a000-000000000031";

    /**
     * Student ID reserved for simulating an Accounting revocation failure.
     */
    public static final String ITEM_REVOKE_FAILED_STUDENT_ID = "00000000-0000-4000-a000-000000000032";

    /**
     * Student ID reserved for simulating an idempotent nothing-to-revoke reply.
     */
    public static final String ITEM_REVOKED_NOTHING_STUDENT_ID = "00000000-0000-4000-a000-000000000033";

    /**
     * Concrete delegate producing exactly the Kafka outbox row.
     */
    private final OutboxItemRevokeClient delegate;

    /**
     * Dispatcher queuing only committed command delivery.
     */
    private final LoopbackDispatcher dispatcher;

    /**
     * Committed command row repository.
     */
    private final OutboxEventRepository repository;

    /**
     * Short transaction for simulated delivery acknowledgement.
     */
    private final TransactionTemplate transaction;

    /**
     * Seam receiving the simulated revocation reply events.
     */
    private final AccountingItemRevocationEventHandler accountingItemRevocationEventHandler;

    /**
     * Builds the client with collaborators and revocation handler.
     *
     * @param delegateClient concrete outbox append delegate
     * @param loopbackDispatcher loopback post-commit dispatcher
     * @param outboxRepository outbox event repository
     * @param txTemplate transaction boundary for acknowledgement
     * @param revocationEventHandler handler for simulated replies
     */
    @Autowired
    public MockItemRevokeClient(OutboxItemRevokeClient delegateClient,
            LoopbackDispatcher loopbackDispatcher,
            OutboxEventRepository outboxRepository,
            TransactionTemplate txTemplate,
            @Lazy AccountingItemRevocationEventHandler revocationEventHandler) {
        this.delegate = delegateClient;
        this.dispatcher = loopbackDispatcher;
        this.repository = outboxRepository;
        this.transaction = txTemplate;
        this.accountingItemRevocationEventHandler = revocationEventHandler;
    }

    /**
     * Test-convenience constructor omitting reply handler.
     *
     * @param delegateClient concrete outbox append delegate
     * @param loopbackDispatcher loopback post-commit dispatcher
     * @param outboxRepository outbox event repository
     * @param txTemplate transaction boundary for acknowledgement
     */
    public MockItemRevokeClient(OutboxItemRevokeClient delegateClient,
            LoopbackDispatcher loopbackDispatcher,
            OutboxEventRepository outboxRepository,
            TransactionTemplate txTemplate) {
        this(delegateClient, loopbackDispatcher, outboxRepository, txTemplate, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestRevoke(SagaRouting routing, ItemRevokeRequestedPayloadDto request) {
        UUID rowId = delegate.append(routing, request);
        dispatcher.afterCommit(() -> deliver(rowId, routing.organizationId(), request));
    }

    /**
     * Records mock delivery and simulates Accounting revocation replies.
     *
     * @param rowId committed command identifier
     * @param organizationId organization of the command row
     * @param request outbound revocation request
     */
    private void deliver(UUID rowId, UUID organizationId, ItemRevokeRequestedPayloadDto request) {
        transaction.executeWithoutResult(status -> repository.findById(rowId).ifPresent(row -> {
            row.setProcessed(true);
            row.setProcessedAt(Instant.now());
            repository.save(row);
        }));
        LOGGER.info("[MOCK] ITEM_REVOKE_REQUESTED delivery simulated: eventId={}, orderId={}",
                rowId, request.orderId());
        simulateAccountingReply(rowId, organizationId, request);
    }

    /**
     * Dispatches simulated Accounting replies for revocation commands.
     *
     * @param rowId outbox command identifier
     * @param organizationId organization of the command row
     * @param request outbound revocation request
     */
    private void simulateAccountingReply(UUID rowId, UUID organizationId, ItemRevokeRequestedPayloadDto request) {
        if (accountingItemRevocationEventHandler == null) {
            return;
        }
        String studentId = request.studentId();
        if (ITEM_REVOKE_TIMEOUT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Accounting ITEM_REVOKE timeout simulated for orderId={}",
                    request.orderId());
            return;
        }
        String correlationId = rowId.toString();
        if (ITEM_REVOKE_FAILED_STUDENT_ID.equalsIgnoreCase(studentId)) {
            deliverItemRevokeFailed(correlationId, organizationId, request);
        } else {
            deliverItemRevoked(correlationId, organizationId, request);
        }
    }

    /**
     * Simulates Accounting failing item revocation.
     *
     * @param correlationId command event identifier
     * @param organizationId organization of the command row
     * @param request outbound revocation request
     */
    private void deliverItemRevokeFailed(String correlationId, UUID organizationId,
            ItemRevokeRequestedPayloadDto request) {
        ItemRevokeFailedPayloadDto replyPayload = new ItemRevokeFailedPayloadDto(
                correlationId, request.orderId(), request.studentId(), request.courseId(),
                "ACCOUNTING_REVOKE_ERROR", "Simulated mock revoke failure");
        EventEnvelope<ItemRevokeFailedPayloadDto> envelope = EventEnvelope.of(
                AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKE_FAILED,
                ACCOUNTING_PRODUCER, replyPayload).withOrganization(organizationId);
        LOGGER.info("[MOCK] Item revocation failed by Accounting: orderId={}", request.orderId());
        accountingItemRevocationEventHandler.handleItemRevokeFailed(envelope);
    }

    /**
     * Simulates Accounting successfully revoking items.
     *
     * @param correlationId command event identifier
     * @param organizationId organization of the command row
     * @param request outbound revocation request
     */
    private void deliverItemRevoked(String correlationId, UUID organizationId,
            ItemRevokeRequestedPayloadDto request) {
        int count = ITEM_REVOKED_NOTHING_STUDENT_ID.equalsIgnoreCase(request.studentId()) ? 0 : 1;
        ItemRevokedPayloadDto replyPayload = new ItemRevokedPayloadDto(
                correlationId, request.orderId(), request.studentId(), request.courseId(), count);
        EventEnvelope<ItemRevokedPayloadDto> envelope = EventEnvelope.of(
                AccountingItemRevocationEventHandler.EVENT_TYPE_ITEM_REVOKED,
                ACCOUNTING_PRODUCER, replyPayload).withOrganization(organizationId);
        LOGGER.info("[MOCK] Item revoked by Accounting: orderId={}, count={}",
                request.orderId(), count);
        accountingItemRevocationEventHandler.handleItemRevoked(envelope);
    }
}
