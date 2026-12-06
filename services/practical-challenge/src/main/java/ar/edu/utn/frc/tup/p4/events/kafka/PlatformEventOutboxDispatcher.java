package ar.edu.utn.frc.tup.p4.events.kafka;

import io.micrometer.core.instrument.MeterRegistry;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends committed platform events; failed deliveries survive restarts. A failed event is retried without
 * limit, waiting longer each time (see {@link PlatformEventOutboxBackoff}); from the configured attempt on
 * each failure is logged as an error and counted, but the event stays pending.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.events.kafka", name = "enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class PlatformEventOutboxDispatcher {

    /** Counter of the failed deliveries of events that already failed the alert threshold of times. */
    public static final String STUCK_EVENTS = "platform.events.outbox.stuck";

    /** Bounded number of attempts visited in each cycle. */
    private static final int BATCH_SIZE = 50;

    /** Pending events and acknowledgement writes. */
    private final PlatformEventOutboxRepository repository;
    /** Platform bus producer, plain JSON text with no type headers. */
    private final KafkaTemplate<String, String> template;
    /** Bounded broker acknowledgement timeout. */
    private final PlatformEventBusProperties properties;
    /** Validates the stored organization against its current aggregate. */
    private final OutboxOrganizationGuard organizationGuard;
    /** Registry of the stuck-event counter, if the application has one. */
    private final ObjectProvider<MeterRegistry> registry;

    /**
     * Creates the dispatcher.
     * @param outbox pending events
     * @param kafkaTemplate platform bus producer
     * @param busProperties send timeout and retry policy
     * @param outboxOrganizationGuard validates the aggregate owner
     * @param meterRegistry registry of the stuck-event counter, if the application has one
     */
    public PlatformEventOutboxDispatcher(PlatformEventOutboxRepository outbox,
            @Qualifier(PlatformEventBusKafkaConfiguration.TEMPLATE_BEAN_NAME) KafkaTemplate<String, String> kafkaTemplate,
            PlatformEventBusProperties busProperties, OutboxOrganizationGuard outboxOrganizationGuard,
            ObjectProvider<MeterRegistry> meterRegistry) {
        this.repository = outbox;
        this.template = kafkaTemplate;
        this.properties = busProperties;
        this.organizationGuard = outboxOrganizationGuard;
        this.registry = meterRegistry;
    }

    /**
     * Retries a bounded batch without holding a transaction during broker
     * calls. Legacy envelopes receive the validated stored organization;
     * event id, timestamp, topic, key and payload survive restarts unchanged.
     */
    @Scheduled(fixedDelayString = "${app.events.kafka.outbox-interval:2s}",
            scheduler = PlatformEventBusKafkaConfiguration.PLATFORM_EVENT_OUTBOX_SCHEDULER)
    public void dispatch() {
        for (PlatformEventOutboxEntity row : repository.findPending(Instant.now(), PageRequest.of(0, BATCH_SIZE))) {
            if (!organizationGuard.matches(row.getAggregateType(), row.getMessageKey(), row.getOrganizationId())) {
                log.error("Event {} for {} has no matching organization owner", row.getId(), row.getMessageKey());
                continue;
            }
            try {
                template.send(recordOf(row))
                        .get(properties.getSendTimeoutMs(), TimeUnit.MILLISECONDS);
                repository.markPublished(row.getId(), Instant.now());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | TimeoutException | RuntimeException failure) {
                recordFailure(row, failure);
            }
        }
    }

    /**
     * Projects a validated outbox row into the shared plain-text Kafka contract.
     * @param row event with its persisted organization already checked
     * @return envelope and matching organization header
     */
    private static ProducerRecord<String, String> recordOf(PlatformEventOutboxEntity row) {
        var record = new ProducerRecord<>(row.getTopic(), row.getMessageKey(),
                PlatformEventWire.withOrganization(row.getEventBody(), row.getOrganizationId()));
        if (row.getOrganizationId() != null) {
            record.headers().add(new RecordHeader(PlatformEventWire.ORGANIZATION_ID,
                    row.getOrganizationId().toString().getBytes(StandardCharsets.UTF_8)));
        }
        return record;
    }

    /**
     * Schedules the next attempt of a row that failed and raises the alert once it keeps failing. The
     * stack trace is not logged on every attempt, so a broker that is down does not flood the log.
     * @param row the queue row that failed
     * @param failure why the delivery failed
     */
    private void recordFailure(PlatformEventOutboxEntity row, Exception failure) {
        int failedAttempts = row.getAttempts() + 1;
        Duration wait = PlatformEventOutboxBackoff.delay(failedAttempts, properties.getOutboxInitialBackoff(),
                properties.getOutboxMaxBackoff());
        Instant next = Instant.now().plus(wait);
        try {
            repository.markFailed(row.getId(), failedAttempts, next);
        } catch (RuntimeException databaseFailure) {
            log.warn("Event {} for {} failed but its retry schedule was not saved: {}", row.getId(),
                    row.getMessageKey(), databaseFailure.toString());
        }
        if (failedAttempts >= properties.getOutboxAlertAttempts()) {
            log.error("Event {} for {} is still pending after {} attempts; next attempt in {}: {}", row.getId(),
                    row.getMessageKey(), failedAttempts, wait, failure.toString());
            MeterRegistry meters = registry.getIfAvailable();
            if (meters != null) {
                meters.counter(STUCK_EVENTS).increment();
            }
        } else {
            log.warn("Event {} for {} remains pending after {} attempts; next attempt in {}: {}", row.getId(),
                    row.getMessageKey(), failedAttempts, wait, failure.toString());
        }
    }
}
