package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.services.OutboxPublisherService;
import ar.edu.utn.frc.tup.p4.configs.OutboxPublisherProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Forwards the pending Outbox rows to Kafka.
 * The payload already holds the envelope built by US-01 T4.
 * The trace context stored with each row travels as Kafka headers (US-02 T11).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxPublisherServiceImpl implements OutboxPublisherService {

    /** Kafka header carrying the identifier of the originating HTTP request. */
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    /** Kafka header carrying the W3C trace context of the originating HTTP request. */
    private static final String TRACEPARENT_HEADER = "traceparent";

    /** Kafka header carrying the organization associated with the event. */
    private static final String ORGANIZATION_HEADER = "organization_id";

    /** Suffix of the Dead Letter Topic that T11 provisions for every topic. */
    private static final String DLT_SUFFIX = ".DLT";

    /** Longest time one replica holds the publisher (ShedLock lockAtMostFor). */
    static final String LOCK_AT_MOST_FOR = "PT5M";

    /** End of the lease kept free for the queries and saves of the last row. */
    static final Duration LEASE_MARGIN = Duration.ofSeconds(30);

    /** Access to the Outbox rows. */
    private final OutboxMessageRepository outboxMessageRepository;

    /** Kafka publication client using StringSerializer. */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /** Settings of this publisher. */
    private final OutboxPublisherProperties outboxPublisherProperties;

    /** Measures how much of the lease the batch has used. */
    private final Clock clock;

    // A row can take two sends (the topic, then the DLT), each up to
    // send-block-ms (send() waiting for metadata) plus send-timeout-ms (the
    // ack). With such values no row fits in the lease, so the service does
    // not start instead of never publishing.
    /**
     * Checks that one row in its worst case fits in the lease of the publisher.
     *
     * @throws IllegalStateException when two sends plus the margin exceed the lease
     */
    @PostConstruct
    void checkLeaseFitsOneRow() {
        if (latestRowStart().compareTo(Duration.ZERO) <= 0) {
            throw new IllegalStateException("outbox.publisher.send-timeout-ms="
                    + outboxPublisherProperties.getSendTimeoutMs() + " and send-block-ms="
                    + outboxPublisherProperties.getSendBlockMs() + " leave no time for one row in the "
                    + LOCK_AT_MOST_FOR + " lease of the outbox publisher");
        }
    }

    // ShedLock frees the lock after LOCK_AT_MOST_FOR even if this replica is
    // still publishing, and then another replica could publish the same keys
    // in parallel. So the batch starts a row only while that row, in its
    // worst case, still ends inside the lease; the rest waits for the next
    // cycle, oldest first, so the order per key holds. A longer lease would
    // fit bigger batches but delay the takeover after a replica dies.
    /**
     * Publishes the pending batch, from the oldest row to the newest one.
     * Only rows whose backoff window has elapsed are picked. A row that stays
     * pending holds back the newer rows of its key until the next cycle. The
     * batch stops before the lock of the publisher can expire.
     */
    @Override
    @Scheduled(
            initialDelayString = "${outbox.publisher.initial-delay-ms}",
            fixedDelayString = "${outbox.publisher.fixed-delay-ms}")
    @SchedulerLock(name = "outboxPublisher", lockAtMostFor = LOCK_AT_MOST_FOR)
    public void publishPendingMessages() {
        Instant lastRowStart = clock.instant().plus(latestRowStart());
        Pageable batch = PageRequest.of(0, outboxPublisherProperties.getBatchSize());
        List<OutboxMessage> pendingMessages = outboxMessageRepository.findReadyToPublish(
                OutboxStatus.PENDING, OffsetDateTime.now(ZoneOffset.UTC), batch);
        Set<String> blockedKeys = new HashSet<>();
        for (int index = 0; index < pendingMessages.size(); index++) {
            if (Thread.currentThread().isInterrupted()) {
                log.info("Outbox batch publishing cancelled due to thread interruption");
                return;
            }
            OutboxMessage pendingMessage = pendingMessages.get(index);
            if (blockedKeys.contains(pendingMessage.getParamKey())) {
                continue;
            }
            if (clock.instant().isAfter(lastRowStart)) {
                log.info("Outbox batch stopped before the end of its lock, {} rows left for the next cycle",
                        pendingMessages.size() - index);
                return;
            }
            if (!publishOne(pendingMessage)) {
                blockedKeys.add(pendingMessage.getParamKey());
            }
        }
    }

    /**
     * Time after the start of a batch until which a row may still start.
     *
     * @return the lease minus the margin and the worst case of one row
     */
    private Duration latestRowStart() {
        Duration worstSend = Duration.ofMillis(
                outboxPublisherProperties.getSendTimeoutMs() + outboxPublisherProperties.getSendBlockMs());
        Duration worstRow = worstSend.multipliedBy(2);
        return Duration.parse(LOCK_AT_MOST_FOR).minus(LEASE_MARGIN).minus(worstRow);
    }

    /**
     * Publishes one row using its paramKey as Message Key (CA4).
     *
     * @param message the pending row to publish.
     * @return true when the row left PENDING (published or dead-lettered)
     */
    private boolean publishOne(OutboxMessage message) {
        try {
            kafkaTemplate
                    .send(toProducerRecord(resolveTopic(message), message))
                    .get(outboxPublisherProperties.getSendTimeoutMs(), TimeUnit.MILLISECONDS);
            message.setStatus(OutboxStatus.PUBLISHED);
            message.setPublishedAt(OffsetDateTime.now(ZoneOffset.UTC));
            outboxMessageRepository.save(message);
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            log.error("Interrupted while publishing outbox message {}",
                    message.getId(), interruptedException);
        } catch (ExecutionException | TimeoutException | RuntimeException publishFailure) {
            log.warn("Failed to publish outbox message {} with key {}",
                    message.getId(), message.getParamKey(), publishFailure);
            handleFailedPublish(message);
        }
        return message.getStatus() != OutboxStatus.PENDING;
    }

    /**
     * Applies the exponential backoff or forwards the row to the Dead Letter Topic
     * once the retry budget is exhausted.
     *
     * @param message the row that failed to be published.
     */
    private void handleFailedPublish(OutboxMessage message) {
        int nextAttempt = message.getRetryCount() + 1;
        if (nextAttempt < outboxPublisherProperties.getMaxRetries()) {
            message.setRetryCount(nextAttempt);
            message.setNextAttemptAt(OffsetDateTime.now(ZoneOffset.UTC).plus(Duration.ofMillis(backoffDelayMillis(nextAttempt))));
            outboxMessageRepository.save(message);
            return;
        }
        sendToDeadLetterTopic(message);
    }

    /**
     * Forwards the row to the Dead Letter Topic. If the DLT is also unavailable,
     * the row keeps the PENDING state so the next cycle retries the DLT.
     *
     * @param message the row that exhausted the retry budget.
     */
    private void sendToDeadLetterTopic(OutboxMessage message) {
        String dltTopic = resolveDltTopic(message);
        try {
            kafkaTemplate
                    .send(toProducerRecord(dltTopic, message))
                    .get(outboxPublisherProperties.getSendTimeoutMs(), TimeUnit.MILLISECONDS);
            message.setStatus(OutboxStatus.DEAD_LETTER);
            message.setPublishedAt(OffsetDateTime.now(ZoneOffset.UTC));
            log.warn("Outbox message {} forwarded to DLT {}", message.getId(), dltTopic);
            outboxMessageRepository.save(message);
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            log.error("Interrupted while forwarding outbox message {} to DLT {}",
                    message.getId(), dltTopic, interruptedException);
        } catch (ExecutionException | TimeoutException | RuntimeException dltFailure) {
            log.error("Failed to forward outbox message {} to DLT {}",
                    message.getId(), dltTopic, dltFailure);
            message.setNextAttemptAt(OffsetDateTime.now(ZoneOffset.UTC)
                    .plus(Duration.ofMillis(outboxPublisherProperties.getBackoffMaxMs())));
            outboxMessageRepository.save(message);
        }
    }

    /**
     * Destination topic of a row: its own topic, or the default one.
     * @param message the row to publish
     * @return the topic the row is published to
     */
    private String resolveTopic(OutboxMessage message) {
        if (StringUtils.hasText(message.getTopic())) {
            return message.getTopic();
        }
        return outboxPublisherProperties.getTopic();
    }

    /**
     * Dead Letter Topic of a row: "{topic}.DLT" for routed rows, following
     * the T11 convention, or the configured DLT for the default topic.
     * @param message the row that exhausted its retries
     * @return the Dead Letter Topic of the row
     */
    private String resolveDltTopic(OutboxMessage message) {
        if (StringUtils.hasText(message.getTopic())) {
            return message.getTopic() + DLT_SUFFIX;
        }
        return outboxPublisherProperties.getDltTopic();
    }

    /**
     * Builds the Kafka record of one row: paramKey as key, the untouched
     * envelope as value and its trace context as headers (US-02 T11).
     *
     * @param topic the destination topic.
     * @param message the row to publish.
     * @return the record ready to be sent.
     */
    private ProducerRecord<String, String> toProducerRecord(String topic, OutboxMessage message) {
        ProducerRecord<String, String> producerRecord =
                new ProducerRecord<>(topic, message.getParamKey(), message.getPayload());
        addHeaderIfPresent(producerRecord, REQUEST_ID_HEADER, message.getRequestId());
        addHeaderIfPresent(producerRecord, TRACEPARENT_HEADER, message.getTraceparent());
        addHeaderIfPresent(producerRecord, ORGANIZATION_HEADER,
                message.getOrganizationId() == null ? null : message.getOrganizationId().toString());
        return producerRecord;
    }

    /**
     * Adds a header only when the row knows its value, so the rows written outside
     * an HTTP request are published without empty headers.
     *
     * @param producerRecord the record being built.
     * @param name the header name.
     * @param value the header value, possibly null or blank.
     */
    private void addHeaderIfPresent(ProducerRecord<String, String> producerRecord, String name, String value) {
        if (value != null && !value.isBlank()) {
            producerRecord.headers().add(name, value.getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Computes the exponential backoff delay for the given attempt, capped at the
     * configured maximum to avoid overflow and unbounded waits.
     *
     * @param attempt the attempt number (1 = first retry).
     * @return the delay in milliseconds.
     */
    private long backoffDelayMillis(int attempt) {
        long backoff = outboxPublisherProperties.getBackoffBaseMs();
        for (int i = 1; i < attempt && backoff < outboxPublisherProperties.getBackoffMaxMs(); i++) {
            backoff = Math.min(backoff * 2L, outboxPublisherProperties.getBackoffMaxMs());
        }
        return Math.min(backoff, outboxPublisherProperties.getBackoffMaxMs());
    }
}
