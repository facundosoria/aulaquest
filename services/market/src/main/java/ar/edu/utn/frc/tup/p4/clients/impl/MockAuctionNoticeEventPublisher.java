package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.AuctionNoticeEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

/**
 * Mock-transport decorator of {@link OutboxAuctionNoticeEventPublisher}
 * (US-8395 / Task-11471), mirroring {@code MockGoalEventPublisher}: the
 * outbox row is written in the caller's transaction and, after commit, the
 * loopback logs the envelope and marks the row processed, standing in for
 * the relay.
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockAuctionNoticeEventPublisher implements AuctionNoticeEventPublisher {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockAuctionNoticeEventPublisher.class);

    /**
     * Real outbox publisher this decorator delegates to.
     */
    private final OutboxAuctionNoticeEventPublisher outboxPublisher;

    /**
     * Dispatcher running the delivery after the caller's commit.
     */
    private final LoopbackDispatcher loopbackDispatcher;

    /**
     * Repository used to mark the row processed.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Transaction boundary of the simulated delivery.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Builds the decorator.
     *
     * @param delegatePublisher real outbox publisher
     * @param dispatcher        after-commit loopback dispatcher
     * @param repository        outbox repository
     * @param txTemplate        transaction template of the delivery
     */
    public MockAuctionNoticeEventPublisher(OutboxAuctionNoticeEventPublisher delegatePublisher,
                                           LoopbackDispatcher dispatcher,
                                           OutboxEventRepository repository,
                                           TransactionTemplate txTemplate) {
        this.outboxPublisher = delegatePublisher;
        this.loopbackDispatcher = dispatcher;
        this.outboxEventRepository = repository;
        this.transactionTemplate = txTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void publish(String topic, UUID organizationId, Long noticeId, String messageKey,
            EventEnvelope<?> envelope) {
        outboxPublisher.publish(topic, organizationId, noticeId, messageKey, envelope);
        UUID rowId = envelope.eventId();
        loopbackDispatcher.afterCommit(() -> deliver(rowId, topic, envelope));
    }

    /**
     * Simulates the relay: logs the envelope and marks its row processed.
     *
     * @param rowId    outbox row id, the envelope's event id
     * @param topic    destination topic
     * @param envelope delivered envelope
     */
    private void deliver(UUID rowId, String topic, EventEnvelope<?> envelope) {
        LOGGER.info("[MOCK] Publishing auction notice: topic={}, envelope={}", topic, envelope);
        transactionTemplate.executeWithoutResult(status ->
                outboxEventRepository.findById(rowId).ifPresent(row -> {
                    row.setProcessed(true);
                    row.setProcessedAt(Instant.now());
                    outboxEventRepository.save(row);
                }));
    }
}
