package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.configs.OutboxFailureMetrics;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.OutboxRelayService;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Implementation of {@link OutboxRelayService} (US-138 T07, design KD6;
 * bounded retries: US-5219 T06). Sends each row of a batch in order, keyed
 * by its own {@code message_key} or, for order rows without one, by the
 * order's {@code studentId} (KD5), and marks it {@code processed} after the
 * send ack (at-least-once; consumer dedupe absorbs a redelivery, KD7). A
 * retry resends the stored row unchanged.
 *
 * <p>A failed send never ends the tick. The row waits
 * {@code backoffBaseMs * 2^(attempts-1)} ms (capped at {@code backoffMaxMs});
 * after {@code maxAttempts} failures it is left {@code failed}. Order is kept
 * per key: a key whose row failed or waits is blocked for the tick.</p>
 *
 * <p>An interrupt or a closed producer ({@link OutboxRetryPolicy}) ends the
 * tick and is never a failed attempt. Kafka-only (KD1): registered only
 * under the {@code kafka} transport.</p>
 */
@Service
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class OutboxRelayServiceImpl implements OutboxRelayService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxRelayServiceImpl.class);

    /**
     * Kafka header that carries the organization of the row, next to the
     * {@code organization_id} of the envelope (identity adoption, B3).
     */
    public static final String ORGANIZATION_ID_HEADER = "organization_id";

    /**
     * Bound on the blocking wait for a single send acknowledgment.
     */
    private static final long SEND_TIMEOUT_SECONDS = 5L;

    /**
     * Largest left shift applied to the backoff base: keeps the doubling
     * inside the range of a {@code long}.
     */
    private static final int MAX_BACKOFF_SHIFT = Long.SIZE - 2;

    /**
     * Pages scanned per tick at most, so a long run of rows in backoff
     * cannot make one tick unbounded.
     */
    private static final int MAX_PAGES_PER_TICK = 10;

    /**
     * Prefix of the ordering group of a row that has a message key.
     */
    private static final String KEY_GROUP_PREFIX = "key:";

    /**
     * Prefix of the ordering group of a row without a message key.
     */
    private static final String AGGREGATE_GROUP_PREFIX = "aggregate:";

    /**
     * Repository for reading pending rows and marking them delivered.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Repository used to resolve the {@code aggregate_id} of an order row
     * without its own message key to the order's {@code studentId} (KD5).
     */
    private final OrderRepository orderRepository;

    /**
     * Producer used to deliver each row to its topic.
     */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /**
     * Programmatic transaction boundary: a distinct short transaction per
     * {@code processed} mark or failure record, so the producer ack never
     * holds a pooled DB connection.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Externalized relay tuning (batch size, retry limits), read live on
     * every tick so configured values actually take effect (KD6).
     */
    private final MessagingProperties messagingProperties;

    /**
     * Application clock: tells whether a waiting row is due and stamps the
     * next attempt time of a failed one.
     */
    private final Clock clock;

    /**
     * Counts the ticks ended because the producer was closed.
     */
    private final OutboxFailureMetrics failureMetrics;

    /**
     * Builds the relay service with its collaborators.
     *
     * @param eventRepository repository for pending outbox rows
     * @param ordersRepository repository used to resolve the order rows' message key
     * @param producer producer used to deliver each row
     * @param txTemplate short-transaction boundary for each row update
     * @param properties externalized relay tuning (batch size, retry limits)
     * @param appClock application clock for the retry schedule
     * @param outboxFailureMetrics meters of the failed rows and closed-producer ticks
     */
    public OutboxRelayServiceImpl(OutboxEventRepository eventRepository, OrderRepository ordersRepository,
            KafkaTemplate<String, String> producer, TransactionTemplate txTemplate,
            MessagingProperties properties, Clock appClock, OutboxFailureMetrics outboxFailureMetrics) {
        this.outboxEventRepository = eventRepository;
        this.orderRepository = ordersRepository;
        this.kafkaTemplate = producer;
        this.transactionTemplate = txTemplate;
        this.messagingProperties = properties;
        this.clock = appClock;
        this.failureMetrics = outboxFailureMetrics;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void relayPendingEvents() {
        int batchSize = messagingProperties.getRelay().getBatchSize();
        Limit limit = Limit.of(batchSize);
        Instant tickStart = Instant.now(clock);
        Set<String> blockedGroups = new HashSet<>();
        int sendBudget = batchSize;
        List<OutboxEventEntity> page = outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(
                limit);
        // Rows in backoff are skipped without spending the send budget,
        // so the tick pages past them instead of letting them fill the
        // batch and starve newer rows; their groups stay blocked to keep
        // the per-key order.
        for (int pages = 1; !page.isEmpty(); pages++) {
            sendBudget = relayPage(page, tickStart, blockedGroups, sendBudget);
            if (sendBudget <= 0 || page.size() < batchSize || pages >= MAX_PAGES_PER_TICK) {
                return;
            }
            OutboxEventEntity last = page.get(page.size() - 1);
            page = outboxEventRepository.findPendingAfter(last.getCreatedAt(), last.getId(), limit);
        }
    }

    /**
     * Sends the due rows of one page, oldest first, skipping the groups
     * already blocked and blocking the group of every row in backoff.
     *
     * @param page rows of this page, oldest first
     * @param tickStart instant the tick started, against which backoff ends
     * @param blockedGroups groups held back for the rest of the tick
     * @param sendBudget sends still allowed in this tick
     * @return sends still allowed after this page, 0 to end the tick
     */
    private int relayPage(List<OutboxEventEntity> page, Instant tickStart, Set<String> blockedGroups,
            int sendBudget) {
        Map<Long, String> studentIdByOrderId = resolveStudentIds(page);
        int budget = sendBudget;
        for (int i = 0; i < page.size() && budget > 0; i++) {
            OutboxEventEntity row = page.get(i);
            String key = keyOf(row, studentIdByOrderId);
            String group = groupOf(row, key);
            if (blockedGroups.contains(group)) {
                continue;
            }
            if (isWaiting(row, tickStart)) {
                blockedGroups.add(group);
                continue;
            }
            budget--;
            if (!deliver(row, key, group, blockedGroups)) {
                return 0;
            }
        }
        return budget;
    }

    /**
     * Sends one due row and records the outcome: processed on success, a
     * failed attempt (blocking the row's group while it waits) on failure.
     *
     * @param row the row to send
     * @param key its message key
     * @param group its ordering group
     * @param blockedGroups groups held back for the rest of the tick
     * @return {@code false} when the send was interrupted and the tick must
     *     end, {@code true} otherwise
     */
    private boolean deliver(OutboxEventEntity row, String key, String group, Set<String> blockedGroups) {
        try {
            sendAndAck(row, key);
        } catch (InterruptedException ex) {
            return endTickOnInterrupt(row, ex);
        } catch (Exception ex) {
            if (OutboxRetryPolicy.isInterrupt(ex)) {
                return endTickOnInterrupt(row, ex);
            }
            if (OutboxRetryPolicy.isProducerClosed(ex)) {
                return endTickOnProducerClosed(row, ex);
            }
            if (!recordFailure(row, ex)) {
                blockedGroups.add(group);
            }
            return true;
        }
        markProcessed(row.getId());
        return true;
    }

    /**
     * Restores the interrupt flag; no attempt is counted and no failure is
     * recorded (RB5).
     *
     * @param row the row being sent
     * @param cause the interrupt
     * @return {@code false}: the tick ends
     */
    private static boolean endTickOnInterrupt(OutboxEventEntity row, Exception cause) {
        Thread.currentThread().interrupt();
        LOGGER.warn("Outbox relay interrupted while sending id={} ({}); ending this tick", row.getId(),
                cause.getClass().getSimpleName());
        return false;
    }

    /**
     * The producer was closed, typically by a shutdown during a rollout: no
     * attempt is counted and no failure is recorded, so the row stays pending
     * and is sent after the restart (RB5). The interrupt flag is not touched.
     * The tick is counted once in {@code market.outbox.producer_closed}, so a
     * producer that stays closed is visible to the alerts.
     *
     * @param row the row being sent
     * @param cause the closed-producer error
     * @return {@code false}: the tick ends
     */
    private boolean endTickOnProducerClosed(OutboxEventEntity row, Exception cause) {
        LOGGER.warn("Outbox relay producer closed while sending id={} ({}); ending this tick, the row stays pending",
                row.getId(), cause.getMessage());
        failureMetrics.recordProducerClosed();
        return false;
    }

    /**
     * Whether the row is still waiting out the backoff of a failed send.
     *
     * @param row outbox row
     * @param tickStart instant the tick started
     * @return {@code true} when its next attempt is after the tick start
     */
    private static boolean isWaiting(OutboxEventEntity row, Instant tickStart) {
        return row.getNextAttemptAt() != null && row.getNextAttemptAt().isAfter(tickStart);
    }

    /**
     * Resolves the {@code studentId} message key for every distinct order
     * referenced by an order row without its own key, in a single batched
     * lookup (KD5). Rows of other aggregates never reach the order lookup.
     *
     * @param batch the current relay batch
     * @return a map from {@code orderId} to {@code studentId}
     */
    private Map<Long, String> resolveStudentIds(List<OutboxEventEntity> batch) {
        List<Long> orderIds = batch.stream()
                .filter(OutboxRelayServiceImpl::isKeyedByStudent)
                .map(OutboxEventEntity::getAggregateId)
                .distinct()
                .toList();
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        return orderRepository.findAllById(orderIds).stream()
                .collect(Collectors.toMap(OrderEntity::getId, OrderEntity::getStudentId));
    }

    /**
     * Chooses the message key of one row: the key the writer stored with it
     * (US-1052 T03) or, for an order row without one, its order's
     * {@code studentId} (KD5).
     *
     * @param row the outbox row about to be sent
     * @param studentIdByOrderId keys resolved for the batch's order rows
     * @return the message key, or {@code null} when the order no longer exists
     */
    private static String keyOf(OutboxEventEntity row, Map<Long, String> studentIdByOrderId) {
        if (isKeyedByStudent(row)) {
            return studentIdByOrderId.get(row.getAggregateId());
        }
        return row.getMessageKey();
    }

    /**
     * Names the group whose rows must keep their order: the message key, or
     * {@code aggregateType:aggregateId} for a row without a key, so keyless
     * rows of unrelated aggregates do not block each other.
     *
     * @param row the outbox row
     * @param key the row's message key, possibly {@code null}
     * @return the ordering group of the row
     */
    private static String groupOf(OutboxEventEntity row, String key) {
        if (key != null) {
            return KEY_GROUP_PREFIX + key;
        }
        return AGGREGATE_GROUP_PREFIX + row.getAggregateType() + ":" + row.getAggregateId();
    }

    /**
     * Tells whether a row takes its key from its order's {@code studentId}:
     * an order row written without its own message key (KD5).
     *
     * @param row the outbox row
     * @return {@code true} for an order row without a stored key
     */
    private static boolean isKeyedByStudent(OutboxEventEntity row) {
        return OutboxEventEntity.AGGREGATE_ORDER.equals(row.getAggregateType()) && row.getMessageKey() == null;
    }

    /**
     * Sends one row and blocks, bounded, for the acknowledgment. Any failure
     * is thrown: a send that raises at once (broker down) and a future that
     * completes with an error or times out are handled the same way.
     *
     * @param row the outbox row to send; its organization travels in the {@code
     *     organization_id} header
     * @param key the message key (the row's own key or its order's {@code
     *     studentId})
     * @throws InterruptedException when the wait is interrupted
     * @throws ExecutionException when the send completes with an error
     * @throws TimeoutException when no acknowledgment arrives in time
     */
    private void sendAndAck(OutboxEventEntity row, String key)
            throws InterruptedException, ExecutionException, TimeoutException {
        ProducerRecord<String, String> record = new ProducerRecord<>(row.getTopic(), key, row.getPayload());
        if (row.getOrganizationId() != null) {
            record.headers().add(ORGANIZATION_ID_HEADER,
                    row.getOrganizationId().toString().getBytes(StandardCharsets.UTF_8));
        }
        kafkaTemplate.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Records one failed send of a row in its own short transaction: one more
     * attempt and either the next attempt time or, at the maximum, the
     * failure state. The row is reloaded, so the stored counter is the one
     * that grows.
     *
     * @param row the row whose send failed
     * @param cause what made the send fail
     * @return {@code true} when the row left the retry cycle (it is now failed,
     *     or it no longer exists) and its key may go on, {@code false} when it
     *     waits for a retry and its key stays blocked for this tick
     */
    private boolean recordFailure(OutboxEventEntity row, Exception cause) {
        Boolean released = transactionTemplate.execute(status -> outboxEventRepository.findById(row.getId())
                .map(stored -> {
                    boolean exhausted = applyFailure(stored, cause);
                    outboxEventRepository.save(stored);
                    return exhausted;
                })
                .orElse(true));
        return Boolean.TRUE.equals(released);
    }

    /**
     * Counts one more failed attempt on a stored row and decides what comes
     * next. Never touches the row's identity or payload.
     *
     * @param stored the reloaded row
     * @param cause what made the send fail
     * @return {@code true} when the row is now failed: it reached the maximum
     *     number of attempts
     */
    private boolean applyFailure(OutboxEventEntity stored, Exception cause) {
        MessagingProperties.Relay relay = messagingProperties.getRelay();
        int attempts = stored.getAttempts() + 1;
        stored.setAttempts(attempts);
        if (attempts >= relay.getMaxAttempts()) {
            stored.setFailed(true);
            stored.setNextAttemptAt(null);
            LOGGER.error("Outbox row left in failed state after {} attempts: id={}, topic={}, eventType={}: {}",
                    attempts, stored.getId(), stored.getTopic(), stored.getEventType(), cause.getMessage(), cause);
            return true;
        }
        long delayMs = backoffMs(attempts, relay.getBackoffBaseMs(), relay.getBackoffMaxMs());
        stored.setNextAttemptAt(Instant.now(clock).plusMillis(delayMs));
        String attemptText = attempts + " of " + relay.getMaxAttempts();
        LOGGER.warn("Outbox relay send failed for id={}, topic={}, eventType={} (attempt {}): {}; "
                + "next attempt in {} ms", stored.getId(), stored.getTopic(), stored.getEventType(), attemptText,
                cause.getMessage(), delayMs);
        return false;
    }

    /**
     * Computes the wait before the next attempt: {@code baseMs * 2^(attempts-1)},
     * capped at {@code maxMs}, without overflowing for any attempt count.
     *
     * @param attempts failed attempts so far, at least 1
     * @param baseMs wait after the first failure
     * @param maxMs upper bound of the wait
     * @return the wait, in milliseconds
     */
    private static long backoffMs(int attempts, long baseMs, long maxMs) {
        int shift = Math.max(0, Math.min(attempts - 1, MAX_BACKOFF_SHIFT));
        long delay = baseMs > (Long.MAX_VALUE >> shift) ? Long.MAX_VALUE : baseMs << shift;
        return Math.min(delay, maxMs);
    }

    /**
     * Marks the given row {@code processed = true} in its own short
     * transaction.
     *
     * @param id identifier of the row just successfully sent
     */
    private void markProcessed(UUID id) {
        transactionTemplate.executeWithoutResult(status -> outboxEventRepository.findById(id).ifPresent(row -> {
            row.setProcessed(true);
            row.setProcessedAt(Instant.now(clock));
            outboxEventRepository.save(row);
        }));
    }
}
