package ar.edu.utn.frc.tup.p4.outbox;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes persisted closure events from any number of engine instances.
 * A poll claims a batch in a short transaction, sends it outside any
 * transaction and settles each event in its own short transaction.
 * Delivery is at-least-once: see docs/events/outbox-publisher-scaling.md.
 */
@Service
@ConditionalOnProperty(name = "app.outbox.publisher-enabled", havingValue = "true")
public class OutboxPublisher {
    /** Outbox publication lifecycle. */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxPublisher.class);
    /** Platform topic for challenge events. */
    public static final String TOPIC_RESULTS = "challenges.events";
    /** Maximum wait for Kafka acknowledgment. */
    public static final long KAFKA_TIMEOUT_SECONDS = 5L;
    /** Failed sends from which each failure is an alert; the event stays pending. */
    public static final int ALERT_THRESHOLD = 10;
    /** First wait after a failed send. */
    public static final long RETRY_INITIAL_SECONDS = 5L;
    /** Longest wait between retries. */
    public static final long RETRY_MAX_SECONDS = 300L;
    /** Counter of failed sends at or past the alert threshold. */
    public static final String ALERT_METRIC = "outbox.events.retry.alert";
    /** Doublings after which the wait is already past the cap. */
    private static final int MAX_DOUBLINGS = 10;
    /** Age after which an in-flight claim can be retried. */
    public static final long STALE_CLAIM_THRESHOLD_SECONDS = 60L;
    /** Claim age after which an event is left for recovery, not sent. */
    public static final long SEND_DEADLINE_SECONDS = STALE_CLAIM_THRESHOLD_SECONDS / 2;
    /** Maximum rows loaded in one poll. */
    public static final int DEFAULT_BATCH_SIZE = 50;
    /** Kafka header with the organization of the event. */
    public static final String ORGANIZATION_ID = "organization_id";

    /** Persisted events awaiting publication. */
    private final OutboxEventRepository events;
    /** Kafka transport. */
    private final KafkaTemplate<String, String> kafka;
    /** Time source for claim, acknowledgment, and retry metadata. */
    private final Clock clock;
    /** Short transactions around claiming and settling events. */
    private final TransactionTemplate transactions;
    /** Configured destination topic. */
    private final String topic;
    /** Retry alert telemetry. */
    private MeterRegistry meters = new SimpleMeterRegistry();

    /** Creates the publisher.
     * @param repository persisted event access
     * @param kafkaTemplate string-keyed Kafka producer
     * @param timeSource application clock
     * @param transactionManager transaction manager for the claim and settlement steps
     * @param targetTopic configured results topic
     */
    public OutboxPublisher(OutboxEventRepository repository, KafkaTemplate<String, String> kafkaTemplate,
            Clock timeSource, PlatformTransactionManager transactionManager,
            @Value("${app.kafka.topic.results:challenges.events}") String targetTopic) {
        events = repository;
        kafka = kafkaTemplate;
        clock = timeSource;
        transactions = new TransactionTemplate(transactionManager);
        topic = targetTopic;
    }

    /** Sets the registry the retry alert is counted in.
     * @param registry application meter registry
     */
    @Autowired(required = false)
    void setMeters(MeterRegistry registry) {
        meters = registry;
    }

    /** Claims a batch, sends it outside any transaction, settles each event. */
    @Scheduled(fixedDelayString = "${app.outbox.publish-interval-ms:2000}", scheduler = "outboxTaskScheduler")
    public void publishPendingEvents() {
        LocalDateTime claimedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        List<OutboxEventEntity> claimed = transactions.execute(status -> claimBatch(claimedAt));
        if (claimed == null) {
            return;
        }
        for (OutboxEventEntity event : claimed) {
            if (Duration.between(claimedAt, LocalDateTime.now(clock)).getSeconds() >= SEND_DEADLINE_SECONDS) {
                LOGGER.warn("OUTBOX_CLAIM_DEMORADO_DEJADO_PARA_RECUPERACION id={} aggregateId={}",
                        event.getId(), event.getAggregateId());
                continue;
            }
            publish(event);
        }
    }

    // 5 s doubling up to 5 min, the same policy as the producers and the consumer.
    // The shift is capped far below 61: 5 << 61 already overflows to a negative wait.
    static long calculateBackoffSeconds(int attemptCount) {
        int doublings = Math.min(Math.max(0, attemptCount - 1), MAX_DOUBLINGS);
        return Math.min(RETRY_MAX_SECONDS, RETRY_INITIAL_SECONDS << doublings);
    }

    private List<OutboxEventEntity> claimBatch(LocalDateTime claimedAt) {
        LocalDateTime staleBefore = claimedAt.minusSeconds(STALE_CLAIM_THRESHOLD_SECONDS);
        List<OutboxEventEntity> claimable = events.lockClaimableSkippingLocked(
                staleBefore, claimedAt, DEFAULT_BATCH_SIZE);
        List<OutboxEventEntity> claimed = new ArrayList<>();
        if (claimable == null) {
            return claimed;
        }
        for (OutboxEventEntity event : claimable) {
            if (event.getStatus() == OutboxEventStatus.PUBLISHING) {
                LOGGER.warn("OUTBOX_CLAIM_HUERFANO_RECUPERADO id={} aggregateId={} publishingStartedAt={}",
                        event.getId(), event.getAggregateId(), event.getPublishingStartedAt());
            }
            event.setStatus(OutboxEventStatus.PUBLISHING);
            event.setPublishingStartedAt(claimedAt);
            event.setUpdatedAt(claimedAt);
            events.save(event);
            claimed.add(event);
        }
        return claimed;
    }

    private void publish(OutboxEventEntity claimed) {
        try {
            kafka.send(record(claimed))
                    .get(KAFKA_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            settle(claimed, current -> recordFailure(current, failure));
            return;
        } catch (Exception failure) {
            settle(claimed, current -> recordFailure(current, failure));
            return;
        }
        settle(claimed, this::recordPublished);
    }

    private void settle(OutboxEventEntity claimed, Consumer<OutboxEventEntity> outcome) {
        transactions.executeWithoutResult(status -> events.findByIdForUpdate(claimed.getId())
                .filter(current -> ownsClaim(current, claimed))
                .ifPresentOrElse(current -> {
                    outcome.accept(current);
                    events.save(current);
                }, () -> LOGGER.warn("OUTBOX_CLAIM_PERDIDO_RESULTADO_DESCARTADO id={} aggregateId={}",
                        claimed.getId(), claimed.getAggregateId())));
    }

    private static boolean ownsClaim(OutboxEventEntity current, OutboxEventEntity claimed) {
        return current.getStatus() == OutboxEventStatus.PUBLISHING
                && Objects.equals(current.getPublishingStartedAt(), claimed.getPublishingStartedAt());
    }

    /** Builds the record: stored bytes untouched, row organization as a header.
     * Rows older than organizations keep their exact payload and carry it only
     * in the header, from the backfilled column.
     * @param event claimed outbox row
     * @return record to send
     */
    ProducerRecord<String, String> record(OutboxEventEntity event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, messageKey(event), event.getPayload());
        record.headers().add(ORGANIZATION_ID, event.getOrganizationId().toString().getBytes(StandardCharsets.UTF_8));
        return record;
    }

    private static String messageKey(OutboxEventEntity event) {
        String key = event.getMessageKey();
        return key == null || key.isBlank() ? event.getAggregateId().toString() : key;
    }

    private void recordPublished(OutboxEventEntity event) {
        LocalDateTime acknowledgedAt = LocalDateTime.now(clock);
        event.setStatus(OutboxEventStatus.PUBLISHED);
        event.setPublishedAt(acknowledgedAt);
        event.setUpdatedAt(acknowledgedAt);
        event.setLastError(null);
        LOGGER.info("OUTBOX_EVENTO_PUBLICADO id={} aggregateId={} topic={}",
                event.getId(), event.getAggregateId(), topic);
    }

    private void recordFailure(OutboxEventEntity event, Exception failure) {
        LocalDateTime failedAt = LocalDateTime.now(clock);
        int attempts = (event.getAttemptCount() == null ? 0 : event.getAttemptCount()) + 1;
        event.setAttemptCount(attempts);
        event.setUpdatedAt(failedAt);
        String error = failure.getMessage() != null ? failure.getMessage() : failure.toString();
        event.setLastError(error);
        // Never abandoned: it stays pending and is skipped until publish_at.
        event.setStatus(OutboxEventStatus.PENDING);
        event.setPublishAt(failedAt.plusSeconds(calculateBackoffSeconds(attempts)));
        if (attempts >= ALERT_THRESHOLD) {
            meters.counter(ALERT_METRIC).increment();
            LOGGER.error("OUTBOX_EVENTO_REINTENTO_SUPERO_UMBRAL id={} aggregateId={} attemptCount={} error={}",
                    event.getId(), event.getAggregateId(), attempts, error);
        } else {
            LOGGER.warn("OUTBOX_EVENTO_REINTENTO_PROGRAMADO id={} aggregateId={} attemptCount={} error={}",
                    event.getId(), event.getAggregateId(), attempts, error);
        }
    }
}
