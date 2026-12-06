package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

/**
 * Mock-transport {@code @Primary} decorator over
 * {@link OutboxResourceChangedPublisher} (tpi-market#445), like
 * {@link MockGoalEventPublisher}: the outbox row is always written, then
 * after commit {@link LoopbackDispatcher} logs it with {@code [MOCK]} and
 * marks it processed instead of producing to Kafka. A deduped call writes
 * no row, so nothing is delivered.
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockResourceChangedPublisher implements ResourceChangedPublisher {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockResourceChangedPublisher.class);

    /** Delegate writing the outbox row. */
    private final OutboxResourceChangedPublisher delegate;

    /** Dispatcher handing the post-commit delivery to the loopback executor. */
    private final LoopbackDispatcher loopbackDispatcher;

    /** Repository used to mark the delivered row processed. */
    private final OutboxEventRepository outboxEventRepository;

    /** Short transaction marking the row processed. */
    private final TransactionTemplate transactionTemplate;

    /**
     * Builds the publisher with its collaborators.
     *
     * @param delegatePublisher delegate writing the outbox row
     * @param dispatcher dispatcher for the post-commit delivery
     * @param repository repository used to mark the row processed
     * @param txTemplate short-transaction boundary
     */
    public MockResourceChangedPublisher(OutboxResourceChangedPublisher delegatePublisher,
                                        LoopbackDispatcher dispatcher,
                                        OutboxEventRepository repository,
                                        TransactionTemplate txTemplate) {
        this.delegate = delegatePublisher;
        this.loopbackDispatcher = dispatcher;
        this.outboxEventRepository = repository;
        this.transactionTemplate = txTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<UUID> publish(UUID organizationId, String courseId, Long aggregateId,
                                  ResourceChangedPayloadDto payload) {
        Optional<UUID> rowId = delegate.publish(organizationId, courseId, aggregateId, payload);
        rowId.ifPresent(id -> loopbackDispatcher.afterCommit(() -> deliver(id, payload)));
        return rowId;
    }

    /**
     * Runs on the loopback executor after commit: logs the delivery and
     * marks the row processed in its own short transaction.
     *
     * @param rowId identifier of the committed outbox row
     * @param payload the delivered payload, for logging only
     */
    private void deliver(UUID rowId, ResourceChangedPayloadDto payload) {
        LOGGER.info("[MOCK] Publishing event: eventType={}, rowId={}, payload={}",
                ResourceChangedPayloadDto.EVENT_TYPE, rowId, payload);
        MockOutboxRows.markProcessed(transactionTemplate, outboxEventRepository, rowId);
    }
}
