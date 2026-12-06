package com.utn.socialnotifications.notifications.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.OutboxStatus;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The claim keeps several replicas from publishing the same row twice and keeps a row that is not
 * due, or that another replica leased, out of a tick. Those properties are the database's, not
 * Hibernate's: {@code SKIP LOCKED}, the lease update and the {@code next_attempt_at} column added by
 * V138 only exist on a real PostgreSQL, where the migration also has to match the entity.
 *
 * <p>It uses the batch size the application ships with and seeds more rows than fit in one, so two
 * replicas genuinely split the same pending rows. It sets no property of its own: a different
 * configuration would be a Spring context of its own in the shared test cache, and evicting any
 * cached context drops the tables of the in-memory database the others use.</p>
 */
@SuppressWarnings("PMD.CommentSize")
class OutboxClaimPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** Batch size the application ships with (app.outbox.batch-size). */
    private static final int BATCH = 50;

    /** Rows seeded for the concurrency case: two batches. */
    private static final int ROWS = 2 * BATCH;

    /** Seconds a claim may hold its transaction open while the other replica arrives. */
    private static final int BARRIER_TIMEOUT_SECONDS = 15;

    /** Origin of the timeline, so ordering is deterministic. */
    private static final Instant ORIGIN = Instant.parse("2026-10-04T12:00:00Z");

    /** Claim under test. */
    @Autowired
    private OutboxClaimer claimer;

    /** Outbox rows. */
    @Autowired
    private OutboxEventRepository repository;

    /** Lets a test hold a claim transaction open. */
    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clearOutbox() {
        repository.deleteAll();
    }

    @Test
    void claimsOnlyTheRowsDueNowOldestFirst() {
        final OutboxEvent second = row(ORIGIN.plusSeconds(10));
        final OutboxEvent first = row(ORIGIN);
        final OutboxEvent notDue = row(Instant.now().plusSeconds(3600));
        repository.saveAllAndFlush(List.of(second, notDue, first));

        final List<OutboxEvent> claimed = claimer.claimDue();

        assertThat(claimed).extracting(OutboxEvent::getEventId)
                .containsExactly(first.getEventId(), second.getEventId());
    }

    @Test
    void aTickClaimsNoMoreThanTheBatch() {
        seed(BATCH + 5);

        assertThat(claimer.claimDue()).hasSize(BATCH);
    }

    @Test
    void aClaimedRowStaysOutOfReachUntilItsLeaseExpires() {
        final OutboxEvent row = row(ORIGIN);
        repository.saveAndFlush(row);

        final List<OutboxEvent> firstClaim = claimer.claimDue();
        assertThat(firstClaim).extracting(OutboxEvent::getEventId).containsExactly(row.getEventId());

        assertThat(claimer.claimDue()).isEmpty();

        final OutboxEvent leased = firstClaim.get(0);
        leased.renewLease(Instant.now().minusSeconds(1));
        repository.saveAndFlush(leased);

        assertThat(claimer.claimDue()).extracting(OutboxEvent::getEventId).containsExactly(row.getEventId());
    }

    @Test
    void twoReplicasClaimDisjointRowsAndEveryRowIsClaimedExactlyOnce() throws Exception {
        final List<UUID> seeded = seed(ROWS);
        final TransactionTemplate template = new TransactionTemplate(transactionManager);
        final CyclicBarrier bothClaimed = new CyclicBarrier(2);

        // Each replica claims in a transaction it holds open until the other has also claimed, so
        // the two claim windows truly overlap instead of running one after the other.
        final Callable<List<UUID>> replica = () -> {
            final List<OutboxEvent> claimed = template.execute(status -> {
                final List<OutboxEvent> rows = claimer.claimDue();
                await(bothClaimed);
                return rows;
            });
            final List<UUID> ids = new ArrayList<>();
            for (OutboxEvent event : claimed == null ? List.<OutboxEvent>of() : claimed) {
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

        assertThat(first).doesNotContainAnyElementsOf(second);
        final List<UUID> all = new ArrayList<>(first);
        all.addAll(second);
        assertThat(all).containsExactlyInAnyOrderElementsOf(seeded);
    }

    @Test
    void aPublishedRowIsStoredPublishedAndABrokerOutageIsStoredAsAPendingRetry() {
        final OutboxEvent delivered = row(ORIGIN);
        final OutboxEvent stuck = row(ORIGIN.plusSeconds(1));
        repository.saveAllAndFlush(List.of(delivered, stuck));
        @SuppressWarnings("unchecked")
        final KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), anyString(), anyString())).thenReturn(
                CompletableFuture.completedFuture(null),
                CompletableFuture.failedFuture(new TimeoutException("broker down")));

        new OutboxRelay(claimer, repository, template, 5, 3000L, 300_000L, 5000L, 30_000L, 2000L).publishPending();

        final OutboxEvent storedDelivered = repository.findById(delivered.getOutboxId()).orElseThrow();
        assertThat(storedDelivered.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(storedDelivered.getPublishedAt()).isNotNull();

        final OutboxEvent storedStuck = repository.findById(stuck.getOutboxId()).orElseThrow();
        assertThat(storedStuck.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(storedStuck.getAttempts()).isEqualTo(1);
        assertThat(storedStuck.getLastError()).contains("broker down");
        assertThat(storedStuck.getNextAttemptAt()).isAfter(Instant.now().plusSeconds(1));
        assertThat(claimer.claimDue()).isEmpty();
    }

    private List<UUID> seed(final int count) {
        final List<UUID> ids = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final OutboxEvent event = row(ORIGIN.plusSeconds(index));
            repository.saveAndFlush(event);
            ids.add(event.getEventId());
        }
        return ids;
    }

    private static OutboxEvent row(final Instant due) {
        final OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "MAIL_DELIVERY_RESULT", "mail_log",
                UUID.randomUUID(), "notifications.events", "{\"ok\":true}", due);
        event.renewLease(due);
        return event;
    }

    private static void await(final CyclicBarrier barrier) {
        try {
            barrier.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException("Replicas did not reach the barrier; a claim is blocking", exception);
        }
    }
}
