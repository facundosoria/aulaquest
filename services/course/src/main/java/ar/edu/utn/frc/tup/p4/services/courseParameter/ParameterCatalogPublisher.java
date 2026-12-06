package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.ParameterCatalogDeclaredPayload;
import ar.edu.utn.frc.tup.p4.events.ParameterCatalogEventTypes;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Publishes the complete Courses parameter catalog after the application is ready. */
@Component
public class ParameterCatalogPublisher {

    /** Kafka key and owner name agreed with Backoffice for the Courses catalog. */
    public static final String OWNER_MICROSERVICE = "T02_COURSES";

    /** Records publications the broker did not accept. */
    private static final Logger LOG = LoggerFactory.getLogger(ParameterCatalogPublisher.class);

    /** Source of the declared parameter snapshot. */
    private final ParameterCatalog catalog;

    /** Captures the catalog envelope as a durable outbox intent. */
    private final OutboxEventPublisher eventPublisher;

    /** Topic, producer and enable flag of the catalog publication. */
    private final KafkaIntegrationProperties properties;

    /**
     * @param parameterCatalog source of the declared snapshot
     * @param publisher Courses event publisher
     * @param integrationProperties catalog topic and producer
     */
    public ParameterCatalogPublisher(ParameterCatalog parameterCatalog,
            OutboxEventPublisher publisher,
            KafkaIntegrationProperties integrationProperties) {
        this.catalog = parameterCatalog;
        this.eventPublisher = publisher;
        this.properties = integrationProperties;
    }

    /**
     * Publishes asynchronously so an unavailable broker never delays application
     * readiness.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void publishOnStartup() {
        if (!properties.isParametersCatalogEnabled()) {
            LOG.info("Parameter catalog publication is disabled");
            return;
        }
        EventEnvelope<ParameterCatalogDeclaredPayload> event = event();
        eventPublisher.publishGlobalTo(properties.getParametersCatalogTopic(), OWNER_MICROSERVICE, event);
    }

    EventEnvelope<ParameterCatalogDeclaredPayload> event() {
        ParameterCatalogDeclaredPayload payload = new ParameterCatalogDeclaredPayload(
                OWNER_MICROSERVICE, ParameterCatalog.CATALOG_VERSION, catalog.toDeclaredParameters());
        return new EventEnvelope<>(UUID.randomUUID(), ParameterCatalogEventTypes.PARAMETER_CATALOG_DECLARED,
                ParameterCatalogEventTypes.PARAMETER_CATALOG_DECLARED_VERSION, Instant.now(),
                properties.getParametersCatalogProducer(), payload);
    }
}
