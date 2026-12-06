package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.configs.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.dtos.events.ParameterCatalogDeclaredPayloadDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes the parameter catalog snapshot, {@code PARAMETER_CATALOG_DECLARED},
 * once on every startup (tpi-market#273, section 4.3). Registered only under
 * the {@code kafka} transport: under {@code mock} there is no Backoffice to
 * read it.
 *
 * <p>The snapshot goes through the outbox, on {@code market.events} with the
 * Kafka key {@code T09_MARKET}, so the startup never waits for Kafka:
 * {@code OutboxRelayJob} delivers the row and retries it with its own
 * backoff. A failure writing the row is logged as a warning and does not stop
 * the startup; the next startup publishes the snapshot again.</p>
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class OutboxParameterCatalogPublisher {

    /**
     * Aggregate id of the catalog row: the aggregate is Mercado itself.
     */
    static final long CATALOG_AGGREGATE_ID = 0L;

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxParameterCatalogPublisher.class);

    /**
     * Source of the snapshot.
     */
    private final ParameterCatalog parameterCatalog;

    /**
     * Shared writer serializing and persisting the outbox row.
     */
    private final OutboxWriter outboxWriter;

    /**
     * Messaging settings: the domain topic and the producer.
     */
    private final MessagingProperties messagingProperties;

    /**
     * Transaction the outbox write requires.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Builds the publisher with its collaborators.
     *
     * @param catalog source of the snapshot
     * @param writer writer persisting the outbox row
     * @param properties messaging settings
     * @param txTemplate transaction boundary of the outbox write
     */
    public OutboxParameterCatalogPublisher(ParameterCatalog catalog, OutboxWriter writer,
            MessagingProperties properties, TransactionTemplate txTemplate) {
        this.parameterCatalog = catalog;
        this.outboxWriter = writer;
        this.messagingProperties = properties;
        this.transactionTemplate = txTemplate;
    }

    /**
     * Writes the snapshot to the outbox once the application is ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void publishOnStartup() {
        ParameterCatalogDeclaredPayloadDto payload = parameterCatalog.snapshot();
        String topic = messagingProperties.getTopics().getMarketEvents();
        try {
            EventEnvelope<ParameterCatalogDeclaredPayloadDto> envelope = EventEnvelope.of(
                    ParameterCatalog.EVENT_TYPE, messagingProperties.getProducer(), payload);
            transactionTemplate.executeWithoutResult(status -> outboxWriter.append(topic,
                    OutboxRouting.platform(CATALOG_AGGREGATE_ID, ParameterCatalog.OWNER_MICROSERVICE), envelope));
            LOGGER.info("Parameter catalog queued: topic={}, catalogVersion={}, parameters={}, eventId={}",
                    topic, payload.catalogVersion(), payload.parameters().size(), envelope.eventId());
        } catch (RuntimeException ex) {
            LOGGER.warn("Could not queue the parameter catalog; the next startup publishes it again: "
                    + "topic={}, catalogVersion={}", topic, payload.catalogVersion(), ex);
        }
    }
}
