package com.utn.socialnotifications.notifications.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Concurrency integration tests for {@link ModerationOutboxClaimer} against real PostgreSQL.
 *
 * <p>Verifies {@code SELECT ... FOR UPDATE SKIP LOCKED}, lease claiming, and mutual exclusion
 * between concurrent workers under multi-instance deployments.</p>
 */
@DisplayName("[RES-01] Moderation Outbox Concurrency PostgreSQL Integration Tests")
@SuppressWarnings("PMD.CommentSize")
class ModerationOutboxClaimPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** Default batch size configured in application. */
    private static final int BATCH = 50;

    /** Seeded rows for concurrency test: two full batches. */
    private static final int ROWS = 2 * BATCH;

    /** Barrier timeout in seconds. */
    private static final int BARRIER_TIMEOUT_SECONDS = 15;

    /** Origin timestamp for deterministic ordering. */
    private static final Instant ORIGIN = Instant.parse("2026-10-04T12:00:00Z");

    @Autowired
    private ModerationOutboxClaimer claimer;

    @Autowired
    private ModerationOutboxRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clearOutbox() {
        repository.deleteAll();
    }

    @Test
    @DisplayName("Should claim only rows due now ordered oldest first")
    void claimsOnlyTheRowsDueNowOldestFirst() {
        final ModerationOutboxEvent second = row(ORIGIN.plusSeconds(10));
        final ModerationOutboxEvent first = row(ORIGIN);
        final ModerationOutboxEvent notDue = row(Instant.now().plusSeconds(3600));
        repository.saveAllAndFlush(List.of(second, notDue, first));

        final List<ModerationOutboxEvent> claimed = claimer.claimDue();

        assertThat(claimed).extracting(ModerationOutboxEvent::getEventId)
                .containsExactly(first.getEventId(), second.getEventId());
    }

    @Test
    @DisplayName("Should claim at most batch size rows in a single tick")
    void aTickClaimsNoMoreThanTheBatch() {
        seed(BATCH + 5);

        assertThat(claimer.claimDue()).hasSize(BATCH);
    }

    @Test
    @DisplayName("Should keep claimed row leased until expiration")
    void aClaimedRowStaysOutOfReachUntilItsLeaseExpires() {
        final ModerationOutboxEvent row = row(ORIGIN);
        repository.saveAndFlush(row);

        final List<ModerationOutboxEvent> firstClaim = claimer.claimDue();
        assertThat(firstClaim).extracting(ModerationOutboxEvent::getEventId).containsExactly(row.getEventId());

        // While lease is active, subsequent claim returns empty
        assertThat(claimer.claimDue()).isEmpty();

        // Expire lease
        final ModerationOutboxEvent leased = firstClaim.get(0);
        leased.renewLease(Instant.now().minusSeconds(1));
        repository.saveAndFlush(leased);

        // Expired row can now be claimed again
        assertThat(claimer.claimDue()).extracting(ModerationOutboxEvent::getEventId).containsExactly(row.getEventId());
    }

    @Test
    @DisplayName("Two replicas claim disjoint rows concurrently and every row is claimed exactly once")
    void twoReplicasClaimDisjointRowsAndEveryRowIsClaimedExactlyOnce() throws Exception {
        final List<UUID> seeded = seed(ROWS);
        final TransactionTemplate template = new TransactionTemplate(transactionManager);
        final CyclicBarrier bothClaimed = new CyclicBarrier(2);

        final Callable<List<UUID>> replica = () -> {
            final List<ModerationOutboxEvent> claimed = template.execute(status -> {
                final List<ModerationOutboxEvent> rows = claimer.claimDue();
                await(bothClaimed);
                return rows;
            });
            final List<UUID> ids = new ArrayList<>();
            for (ModerationOutboxEvent event : claimed == null ? List.<ModerationOutboxEvent>of() : claimed) {
                ids.add(event.getEventId());
            }
            return ids;
        };

        final List<UUID> first;
        final List<UUID> second;
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<List<UUID>> firstFuture = pool.submit(replica);
            final Future<List<UUID>> secondFuture = pool.submit(replica);
            first = firstFuture.get(BARRIER_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS);
            second = secondFuture.get(BARRIER_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        // Verify mutual exclusion: no shared elements
        assertThat(first).doesNotContainAnyElementsOf(second);

        // Verify complete partition: combined claims equal exactly the seeded set
        final List<UUID> all = new ArrayList<>(first);
        all.addAll(second);
        assertThat(all).containsExactlyInAnyOrderElementsOf(seeded);
    }

    @Test
    @DisplayName("Two concurrent workers publish each event exactly once without duplicates")
    void twoWorkersPublishEachEventExactlyOnce() throws Exception {
        final List<UUID> seeded = seed(ROWS);
        final List<String> published = new CopyOnWriteArrayList<>();
        final KafkaTemplate<String, String> kafkaTemplate = recordingTemplate(published);

        final ModerationOutboxWorker first = new ModerationOutboxWorker(
                claimer, repository, Optional.of(kafkaTemplate), "chat.events", 5);
        final ModerationOutboxWorker second = new ModerationOutboxWorker(
                claimer, repository, Optional.of(kafkaTemplate), "chat.events", 5);

        final CyclicBarrier start = new CyclicBarrier(2);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> firstRun = pool.submit(() -> {
                await(start);
                first.publishPendingEvents();
            });
            final Future<?> secondRun = pool.submit(() -> {
                await(start);
                second.publishPendingEvents();
            });
            firstRun.get(BARRIER_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS);
            secondRun.get(BARRIER_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(published).containsExactlyInAnyOrderElementsOf(asStrings(seeded));
        assertThat(repository.findAll()).allMatch(event -> event.getStatus() == OutboxStatus.PROCESSED);
    }

    @SuppressWarnings("unchecked")
    private KafkaTemplate<String, String> recordingTemplate(final List<String> published) {
        final KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            final ProducerRecord<String, String> record = invocation.getArgument(0);
            published.add(record.key());
            return CompletableFuture.<SendResult<String, String>>completedFuture(null);
        });
        return template;
    }

    private List<UUID> seed(final int count) {
        final List<UUID> ids = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final UUID eventId = UUID.randomUUID();
            final ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                    .eventId(eventId)
                    .aggregateType("ChatMessage")
                    .aggregateId(eventId.toString())
                    .eventType("MODERATION_DECISION_REVERSED")
                    .payload(eventId.toString())
                    .status(OutboxStatus.PENDING)
                    .retryCount(0)
                    .createdAt(OffsetDateTime.now())
                    .nextAttemptAt(ORIGIN.plusSeconds(index))
                    .build();
            repository.saveAndFlush(event);
            ids.add(eventId);
        }
        return ids;
    }

    private static ModerationOutboxEvent row(final Instant due) {
        return ModerationOutboxEvent.builder()
                .eventId(UUID.randomUUID())
                .aggregateType("ChatMessage")
                .aggregateId(UUID.randomUUID().toString())
                .eventType("MODERATION_DECISION_REVERSED")
                .payload("{\"test\":\"data\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(OffsetDateTime.now())
                .nextAttemptAt(due)
                .build();
    }

    private static void await(final CyclicBarrier barrier) {
        try {
            barrier.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException("Replicas did not reach the barrier; a claim is blocking", exception);
        }
    }

    private static List<String> asStrings(final List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.toList());
    }
}
