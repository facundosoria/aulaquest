package ar.edu.utn.frc.tup.p4.community.integration.kafka.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration tests of {@link OutboxRelay} against a real PostgreSQL 16 container.
 *
 * <p>The relay bean is disabled in the {@code test} profile
 * ({@code app.outbox.relay.enabled=false}), so this IT drives it explicitly: it builds the
 * real relay over the real {@link org.springframework.jdbc.core.JdbcTemplate} and runs
 * {@code publishPending()} inside a {@link TransactionTemplate}, which reproduces the
 * transaction that {@code @Transactional} would open in production without starting the
 * scheduler (and therefore without an interfering first tick).
 *
 * <p>The {@link KafkaTemplate} is a plain Mockito mock, so the assertions stay on the
 * database side: which rows are selected, in which order, how many, and how they are
 * stamped {@code published_at}. End-to-end publishing to a broker is covered by
 * {@code KafkaMessagingIT}.
 */
class OutboxRelayIT extends AbstractIntegrationTest {

    private static final String TOPIC = "courses.events";
    private static final OffsetDateTime FIXED_PUBLISHED_AT = OffsetDateTime.parse("2020-01-01T00:00:00Z");

    /** Mirror of the relay query, used to reason about row locking directly. */
    private static final String SELECT_PENDING_FOR_UPDATE = "SELECT id FROM outbox_events "
            + "WHERE published_at IS NULL ORDER BY created_at FOR UPDATE SKIP LOCKED LIMIT ?";

    @Autowired
    private PlatformTransactionManager transactionManager;

    private KafkaTemplate<String, String> kafkaTemplate;
    private TransactionTemplate txTemplate;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        txTemplate = new TransactionTemplate(transactionManager);
    }

    @Test
    @DisplayName("Publica todos los pendientes y los marca como publicados")
    void publishesAllPendingEventsAndStampsThemPublished() {
        seedPending("COURSE_CREATED", "key-1", minutesAgo(3));
        seedPending("COURSE_CREATED", "key-2", minutesAgo(2));
        seedPending("COURSE_UPDATED", "key-3", minutesAgo(1));

        publishPending(10);

        assertThat(sentKeys(3)).containsExactlyInAnyOrder("key-1", "key-2", "key-3");
        assertThat(pendingCount()).isZero();
    }

    @Test
    @DisplayName("Respeta el limite de batch y avanza en corridas sucesivas")
    void respectsBatchSizeLimitAndProgressesAcrossRuns() {
        for (int i = 0; i < 5; i++) {
            seedPending("COURSE_CREATED", "key-" + i, minutesAgo(10 - i));
        }

        publishPending(2);
        assertThat(pendingCount()).isEqualTo(3);

        publishPending(2);
        assertThat(pendingCount()).isEqualTo(1);

        assertThat(sentKeys(4)).hasSize(4);
    }

    @Test
    @DisplayName("Ignora los eventos ya publicados y no re-publica su fila")
    void skipsAlreadyPublishedEvents() {
        final UUID alreadyPublished = seedPublished("COURSE_CREATED", "key-published",
                minutesAgo(3), FIXED_PUBLISHED_AT);
        seedPending("COURSE_CREATED", "key-pending", minutesAgo(2));

        publishPending(10);

        assertThat(sentKeys(1)).containsExactly("key-pending");
        assertThat(pendingCount()).isZero();
        assertThat(publishedAtEquals(alreadyPublished, FIXED_PUBLISHED_AT)).isTrue();
    }

    @Test
    @DisplayName("Publica primero los eventos mas antiguos (ORDER BY created_at)")
    void publishesOldestFirst() {
        seedPending("COURSE_CREATED", "key-oldest", minutesAgo(3));
        seedPending("COURSE_CREATED", "key-middle", minutesAgo(2));
        seedPending("COURSE_CREATED", "key-newest", minutesAgo(1));

        publishPending(2);

        assertThat(sentKeys(2)).containsExactly("key-oldest", "key-middle");
        assertThat(pendingCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("No publica nada cuando no hay eventos pendientes")
    void doesNothingWhenThereAreNoPendingEvents() {
        publishPending(10);

        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    @DisplayName("Con un broker que no responde, el lote termina en un timeout y los eventos siguen pendientes")
    @SuppressWarnings("unchecked")
    void leavesEventsPendingAndReleasesTheLocksWhenTheBrokerDoesNotAnswer() {
        seedPending("COURSE_CREATED", "key-1", minutesAgo(3));
        seedPending("COURSE_CREATED", "key-2", minutesAgo(2));
        seedPending("COURSE_CREATED", "key-3", minutesAgo(1));
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenAnswer(invocation -> new CompletableFuture<>());

        final long startedAt = System.nanoTime();
        publishPending(10, 1);
        final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        assertThat(elapsedMillis).isLessThan(2_000L);
        assertThat(pendingCount()).isEqualTo(3);
        // The row locks were released with the transaction: the next cycle claims them again.
        final KafkaTemplate<String, String> healthyKafka = mock(KafkaTemplate.class);
        kafkaTemplate = healthyKafka;
        publishPending(10);
        assertThat(sentKeys(3)).containsExactly("key-1", "key-2", "key-3");
        assertThat(pendingCount()).isZero();
    }

    @Test
    @DisplayName("FOR UPDATE SKIP LOCKED: otra transaccion saltea la fila bloqueada")
    void skipLockedSkipsRowsHeldByAnotherTransaction() throws Exception {
        final UUID lockedRow = seedPending("COURSE_CREATED", "key-locked", minutesAgo(3));
        final UUID freeRow = seedPending("COURSE_CREATED", "key-free", minutesAgo(2));

        final CountDownLatch lockHeld = new CountDownLatch(1);
        final CountDownLatch releaseLock = new CountDownLatch(1);
        final AtomicReference<List<UUID>> holderSelection = new AtomicReference<>();
        final AtomicReference<Throwable> holderError = new AtomicReference<>();

        final Thread holder = new Thread(() -> {
            try {
                txTemplate.executeWithoutResult(status -> {
                    holderSelection.set(jdbc.queryForList(SELECT_PENDING_FOR_UPDATE, UUID.class, 1));
                    lockHeld.countDown();
                    await(releaseLock);
                });
            } catch (final RuntimeException e) {
                holderError.set(e);
            }
        });
        holder.start();

        assertThat(lockHeld.await(10, TimeUnit.SECONDS)).isTrue();
        final List<UUID> competitorSelection = txTemplate.execute(status -> {
            // Bound the wait: if SKIP LOCKED were ever removed this query would block on the
            // held row lock, so fail with a lock timeout instead of hanging the whole suite.
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            return jdbc.queryForList(SELECT_PENDING_FOR_UPDATE, UUID.class, 10);
        });

        releaseLock.countDown();
        holder.join(TimeUnit.SECONDS.toMillis(10));

        assertThat(holderError.get()).isNull();
        assertThat(holderSelection.get()).containsExactly(lockedRow);
        assertThat(competitorSelection).containsExactly(freeRow);
    }

    /**
     * Keys of the records sent to {@link #TOPIC}, in send order.
     *
     * @param expected number of sends expected
     * @return message keys
     */
    @SuppressWarnings("unchecked")
    private List<String> sentKeys(final int expected) {
        final ArgumentCaptor<ProducerRecord<String, String>> records = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(expected)).send(records.capture());
        assertThat(records.getAllValues()).extracting(ProducerRecord::topic).containsOnly(TOPIC);
        return records.getAllValues().stream().map(ProducerRecord::key).toList();
    }

    private void publishPending(final int batchSize) {
        publishPending(batchSize, 5);
    }

    private void publishPending(final int batchSize, final int sendTimeoutSeconds) {
        final OutboxRelay relay = new OutboxRelay(jdbc, kafkaTemplate);
        ReflectionTestUtils.setField(relay, "batchSize", batchSize);
        ReflectionTestUtils.setField(relay, "sendTimeoutSeconds", sendTimeoutSeconds);
        txTemplate.executeWithoutResult(status -> relay.publishPending());
    }

    private UUID seedPending(final String eventType, final String key, final OffsetDateTime createdAt) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO outbox_events "
                        + "(id, topic, message_key, event_type, payload, created_at, published_at, organization_id) "
                        + "VALUES (?, ?, ?, ?, ?::jsonb, ?, NULL, ?)",
                id, TOPIC, key, eventType, payloadJson(id), createdAt,
                TestOrganizations.ORGANIZATION_ID);
        return id;
    }

    private UUID seedPublished(final String eventType, final String key,
            final OffsetDateTime createdAt, final OffsetDateTime publishedAt) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO outbox_events "
                        + "(id, topic, message_key, event_type, payload, created_at, published_at, organization_id) "
                        + "VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?)",
                id, TOPIC, key, eventType, payloadJson(id), createdAt, publishedAt,
                TestOrganizations.ORGANIZATION_ID);
        return id;
    }

    private String payloadJson(final UUID id) {
        return "{\"event_id\":\"" + id + "\",\"organization_id\":\""
                + TestOrganizations.ORGANIZATION_ID + "\"}";
    }

    private int pendingCount() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE published_at IS NULL", Integer.class);
    }

    private boolean publishedAtEquals(final UUID id, final OffsetDateTime expected) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT published_at = ?::timestamptz FROM outbox_events WHERE id = ?",
                Boolean.class, expected, id));
    }

    private OffsetDateTime minutesAgo(final long minutes) {
        return OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(minutes);
    }

    private void await(final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<ProducerRecord<String, String>> captureSentRecords(final int expectedCount) {
        final ArgumentCaptor<ProducerRecord<String, String>> records =
                (ArgumentCaptor) ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(expectedCount)).send(records.capture());
        return records.getAllValues();
    }
}
