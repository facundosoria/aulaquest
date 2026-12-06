package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.events.ParameterCatalogDeclaredPayload;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publishes the {@code PARAMETER_CATALOG_DECLARED} snapshot to {@code challenges.events}
 * with explicit key {@code T03_CHALLENGES} on application startup (issue #360).
 *
 * <p>Startup is never blocked by broker unavailability: publication completion is observed
 * asynchronously; failed announcements are retried by the scheduled publisher.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ParameterCatalogPublisher {

    /** Delay before the first retry of a pending startup announcement. */
    private static final long RETRY_INITIAL_DELAY_MS = 1000L;

    /** Diagnostic logger for catalog publication. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ParameterCatalogPublisher.class);

    /** Authoritative parameter catalog definition. */
    private final ParameterCatalog catalog;
    /** String-keyed Kafka producer (nullable in slices without Kafka). */
    private final KafkaTemplate<String, String> kafka;
    /** Jackson 3 serializer for platform event envelopes. */
    private final ObjectMapper mapper;
    /** Application time source. */
    private final Clock clock;
    /** Domain topic where challenge events are published. */
    private final String topic;
    /** Configured producer identity. */
    private final String producer;
    /** Only one send may be outstanding. */
    private final AtomicBoolean inFlight = new AtomicBoolean();
    /** The runtime has reached readiness. */
    private volatile boolean ready;
    /** A completed send ends automatic retries. */
    private volatile boolean announced;
    /** Stable identity reused after an ambiguous send outcome. */
    private Event<ParameterCatalogDeclaredPayload> pendingEvent;
    /** Whether startup publication is enabled. */
    private final boolean enabled;

    /**
     * Creates the catalog publisher.
     *
     * @param parameterCatalog authoritative catalog definition
     * @param kafkaTemplate string-keyed Kafka template, optional in non-Kafka contexts
     * @param objectMapper Jackson 3 serializer
     * @param timeSource application clock
     * @param domainTopic configured domain topic ({@code challenges.events})
     * @param producerName configured producer identity ({@code tema-03-challenges-service})
     * @param publishEnabled whether automatic startup publication is active
     */
    @Autowired
    public ParameterCatalogPublisher(
            ParameterCatalog parameterCatalog,
            @Autowired(required = false) KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            Clock timeSource,
            @Value("${app.kafka.topic.results:challenges.events}") String domainTopic,
            @Value("${app.kafka.producer:" + Event.DEFAULT_PRODUCER + "}") String producerName,
            @Value("${app.administration.catalog-publisher-enabled:${app.outbox.publisher-enabled:true}}")
            boolean publishEnabled) {
        this.catalog = parameterCatalog;
        this.kafka = kafkaTemplate;
        this.mapper = objectMapper;
        this.clock = timeSource;
        this.topic = domainTopic;
        this.producer = producerName;
        this.enabled = publishEnabled;
    }

    /**
     * Publishes the catalog snapshot when the application is ready and publication is enabled.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void publishOnStartup() {
        ready = true;
    }

    /** Retries a pending startup announcement without blocking the readiness event thread. */
    @Scheduled(fixedDelayString = "${app.administration.catalog-retry-delay-ms:30000}", initialDelay = RETRY_INITIAL_DELAY_MS)
    public void publishPending() {
        if (ready && enabled && !announced) {
            publishCatalog();
        }
    }

    /**
     * Builds and publishes the {@code PARAMETER_CATALOG_DECLARED} event to the domain topic
     * under the {@code T03_CHALLENGES} Kafka key without blocking the startup thread.
     */
    public void publishCatalog() {
        if (kafka == null) {
            LOGGER.warn("PARAMETER_CATALOG_PUBLISH_SKIPPED reason=no-kafka-template");
            return;
        }
        if (!inFlight.compareAndSet(false, true)) {
            return;
        }
        if (pendingEvent == null) {
            pendingEvent = buildEvent();
        }
        Event<ParameterCatalogDeclaredPayload> event = pendingEvent;
        try {
            String serialized = mapper.writeValueAsString(event);
            kafka.send(topic, ParameterCatalog.OWNER_MICROSERVICE, serialized)
                    .whenComplete((result, failure) -> {
                        if (failure != null) {
                            LOGGER.warn("PARAMETER_CATALOG_PUBLISH_FAILED catalogVersion={} topic={}",
                                    ParameterCatalog.CATALOG_VERSION, topic, failure);
                        } else {
                            announced = true;
                            LOGGER.info("PARAMETER_CATALOG_DECLARED_PUBLISHED eventId={} catalogVersion={} topic={}",
                                    event.eventId(), ParameterCatalog.CATALOG_VERSION, topic);
                        }
                        inFlight.set(false);
                    });
        } catch (RuntimeException exception) {
            inFlight.set(false);
            LOGGER.warn("PARAMETER_CATALOG_PUBLISH_FAILED catalogVersion={} topic={}",
                    ParameterCatalog.CATALOG_VERSION, topic, exception);
        }
    }

    /**
     * Assembles the platform envelope for the current catalog snapshot. The catalog belongs to the
     * service, not to an organization, so the envelope carries no organization.
     *
     * @return immutable event envelope
     */
    public Event<ParameterCatalogDeclaredPayload> buildEvent() {
        ParameterCatalogDeclaredPayload payload = new ParameterCatalogDeclaredPayload(
                ParameterCatalog.OWNER_MICROSERVICE,
                ParameterCatalog.CATALOG_VERSION,
                catalog.toDeclaredParameters());
        return new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.PARAMETER_CATALOG_DECLARED,
                Event.CURRENT_VERSION,
                Instant.now(clock),
                producer,
                null,
                payload);
    }
}
