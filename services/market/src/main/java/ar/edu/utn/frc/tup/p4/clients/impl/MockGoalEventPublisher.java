package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.GoalEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Mock-transport {@code @Primary} decorator over {@link GoalEventPublisher}
 * (US-9479 T02 / Task-9560), mirroring {@link MockCatalogEventPublisher}.
 * Always writes the outbox row {@link OutboxGoalEventPublisher} would, then
 * hands delivery to {@link LoopbackDispatcher}: after commit, off the request
 * thread, the row is logged with the {@code [MOCK]} prefix and marked
 * {@code processed} instead of producing to Kafka.
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockGoalEventPublisher implements GoalEventPublisher {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockGoalEventPublisher.class);

    /**
     * Delegate performing the actual outbox write.
     */
    private final OutboxGoalEventPublisher outboxGoalEventPublisher;

    /**
     * Dispatcher handing the post-commit delivery to the loopback executor.
     */
    private final LoopbackDispatcher loopbackDispatcher;

    /**
     * Repository used to mark the delivered row processed.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Programmatic transaction boundary: a distinct short transaction for
     * marking the row processed, mirroring the real relay's delivery shape.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Builds the publisher with its collaborators.
     *
     * @param delegatePublisher delegate performing the outbox write
     * @param dispatcher dispatcher for the post-commit delivery
     * @param repository repository used to mark the row processed
     * @param txTemplate short-transaction boundary
     */
    public MockGoalEventPublisher(OutboxGoalEventPublisher delegatePublisher,
                                  LoopbackDispatcher dispatcher,
                                  OutboxEventRepository repository,
                                  TransactionTemplate txTemplate) {
        this.outboxGoalEventPublisher = delegatePublisher;
        this.loopbackDispatcher = dispatcher;
        this.outboxEventRepository = repository;
        this.transactionTemplate = txTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void publish(String topic, UUID organizationId, Long goalId, String messageKey,
                        EventEnvelope<?> envelope) {
        outboxGoalEventPublisher.publish(topic, organizationId, goalId, messageKey, envelope);
        UUID rowId = envelope.eventId();
        loopbackDispatcher.afterCommit(() -> deliver(rowId, topic, envelope));
    }

    /**
     * Runs on the loopback executor, strictly after commit: logs the
     * {@code [MOCK]} delivery, then marks the row processed in its own
     * short transaction.
     *
     * @param rowId identifier of the outbox row just committed
     * @param topic destination topic, for logging only
     * @param envelope the delivered envelope, for logging only
     */
    private void deliver(UUID rowId, String topic, EventEnvelope<?> envelope) {
        LOGGER.info("[MOCK] Publishing event: topic={}, envelope={}", topic, envelope);
        MockOutboxRows.markProcessed(transactionTemplate, outboxEventRepository, rowId);
    }
}
