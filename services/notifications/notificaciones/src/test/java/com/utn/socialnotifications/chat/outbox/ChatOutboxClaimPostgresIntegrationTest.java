package com.utn.socialnotifications.chat.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The lease claim is what keeps several replicas from publishing the same row twice, and what lets
 * a crashed replica's rows come back. Both properties only exist against a real PostgreSQL: the
 * row locks, {@code SKIP LOCKED} and the lease update are the database's, not Hibernate's, so an H2
 * run would prove nothing.
 *
 * <p>It runs with a small batch so two replicas genuinely split the same pending rows instead of one
 * taking everything.</p>
 */
@TestPropertySource(properties = "app.chat.outbox.batch-size=10")
@SuppressWarnings("PMD.CommentSize")
class ChatOutboxClaimPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** Rows seeded for the concurrency cases: two batches at the configured size. */
    private static final int ROWS = 20;

    /** Seconds the first claim may hold its transaction open while the second replica arrives. */
    private static final int BARRIER_TIMEOUT_SECONDS = 15;

    /** Origin of the timeline, so ordering is deterministic. */
    private static final Instant ORIGIN = Instant.parse("2026-10-04T12:00:00Z");

    /** Claim under test. */
    @Autowired
    private ChatOutboxClaimer claimer;

    /** Outbox rows. */
    @Autowired
    private ChatOutboxEventRepository repository;

    /** Lets a test hold a claim transaction open. */
    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clearOutbox() {
        repository.deleteAll();
    }

    @Test
    void twoReplicasClaimDisjointRowsAndEveryEventIsPublishedExactlyOnce() throws Exception {
        final List<UUID> seeded = seed(ROWS);
        final TransactionTemplate template = new TransactionTemplate(transactionManager);
        final CyclicBarrier bothClaimed = new CyclicBarrier(2);
        final List<String> published = new CopyOnWriteArrayList<>();

        // Each replica claims in a transaction it holds open until the other has also claimed, so
        // the two claim windows truly overlap instead of running one after the other.
        final Callable<List<UUID>> replica = () -> {
            final List<ChatOutboxEvent> claimed = template.execute(status -> {
                final List<ChatOutboxEvent> rows = claimer.claimDue();
                await(bothClaimed);
                return rows;
            });
            final List<UUID> ids = new ArrayList<>();
            for (ChatOutboxEvent event : claimed == null ? List.<ChatOutboxEvent>of() : claimed) {
                publishOutsideTheClaim(event, published);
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
        assertThat(allIds(first, second)).containsExactlyInAnyOrderElementsOf(seeded);
        assertThat(published).containsExactlyInAnyOrderElementsOf(asStrings(seeded));
    }

    @Test
    void twoRelaysPublishEachEventExactlyOnce() throws Exception {
        final List<UUID> seeded = seed(ROWS);
        final List<String> published = new CopyOnWriteArrayList<>();
        final KafkaTemplate<String, String> template = recordingTemplate(published);
        final ChatOutboxRelay first = new ChatOutboxRelay(claimer, repository, template, 10, 3000, 5000);
        final ChatOutboxRelay second = new ChatOutboxRelay(claimer, repository, template, 10, 3000, 5000);
        final CyclicBarrier start = new CyclicBarrier(2);

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> firstRun = pool.submit(() -> {
                await(start);
                first.publishDue();
            });
            final Future<?> secondRun = pool.submit(() -> {
                await(start);
                second.publishDue();
            });
            firstRun.get(BARRIER_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS);
            secondRun.get(BARRIER_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(published).containsExactlyInAnyOrderElementsOf(asStrings(seeded));
        assertThat(repository.findAll()).allMatch(event -> event.getStatus() == ChatOutboxStatus.PUBLISHED);
    }

    @Test
    void aRowWhoseLeaseExpiredIsClaimedAgain() {
        final ChatOutboxEvent row = pending(ORIGIN);
        repository.saveAndFlush(row);
        final UUID eventId = row.getEventId();

        final List<ChatOutboxEvent> firstClaim = claimer.claimDue();
        assertThat(firstClaim).extracting(ChatOutboxEvent::getEventId).containsExactly(eventId);

        // While the lease holds, every replica skips the row, so it is not claimed twice.
        assertThat(claimer.claimDue()).isEmpty();

        // The relay that held the lease crashed or time moved past it: the row is due again.
        final ChatOutboxEvent leased = firstClaim.get(0);
        leased.renewLease(Instant.now().minusSeconds(1));
        repository.saveAndFlush(leased);

        assertThat(claimer.claimDue()).extracting(ChatOutboxEvent::getEventId).containsExactly(eventId);
    }

    private void publishOutsideTheClaim(final ChatOutboxEvent event, final List<String> published) {
        published.add(event.getEventId().toString());
        event.markPublished(Instant.now());
        repository.saveAndFlush(event);
    }

    @SuppressWarnings("unchecked")
    private KafkaTemplate<String, String> recordingTemplate(final List<String> published) {
        final KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            final ProducerRecord<String, String> record = invocation.getArgument(0);
            published.add(record.value());
            return CompletableFuture.<SendResult<String, String>>completedFuture(null);
        });
        return template;
    }

    private List<UUID> seed(final int count) {
        final List<UUID> ids = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final UUID eventId = UUID.randomUUID();
            repository.saveAndFlush(
                    new ChatOutboxEvent(eventId, "CHAT_MESSAGE_SENT", "chat_message", UUID.randomUUID(),
                            "chat.events", eventId.toString(), ORIGIN.plusSeconds(index)));
            ids.add(eventId);
        }
        return ids;
    }

    private static ChatOutboxEvent pending(final Instant due) {
        return new ChatOutboxEvent(UUID.randomUUID(), "CHAT_MESSAGE_SENT", "chat_message",
                UUID.randomUUID(), "chat.events", "{\"event_id\":\"same\"}", due);
    }

    private static void await(final CyclicBarrier barrier) {
        try {
            barrier.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException("Replicas did not reach the barrier; a claim is blocking", exception);
        }
    }

    private static List<UUID> allIds(final List<UUID> first, final List<UUID> second) {
        final List<UUID> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    private static List<String> asStrings(final List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.toList());
    }
}
