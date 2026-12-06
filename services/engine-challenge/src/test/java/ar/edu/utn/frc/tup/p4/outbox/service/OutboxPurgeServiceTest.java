package ar.edu.utn.frc.tup.p4.outbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * Unit tests verifying batching mechanics, locking, and error handling in {@link OutboxPurgeService}.
 *
 * <p>Test scenarios covered:
 * <ul>
 *   <li>Single batch execution when candidate records are fewer than the batch size limit.</li>
 *   <li>Multi-batch pagination loop terminating when candidates are exhausted.</li>
 *   <li>Max batches threshold enforcement to prevent unbounded single-run execution cycles.</li>
 *   <li>Chunk failure tolerance preserving prior committed chunks without aborting the entire process.</li>
 *   <li>PostgreSQL advisory locking: skipping execution when locked by another service instance.</li>
 *   <li>Graceful degradation when running on non-PostgreSQL databases (e.g., H2 test profiles).</li>
 *   <li>Handling empty results when no eligible terminal outbox records are present.</li>
 *   <li>Safe execution when no DataSource bean is registered in the application context.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class OutboxPurgeServiceTest {

    /** Terminal statuses the service must pass to the guarded delete. */
    private static final List<OutboxEventStatus> TERMINAL =
            List.of(OutboxEventStatus.PUBLISHED, OutboxEventStatus.CANCELLED);

    /** Fixed reference instant for deterministic clock evaluation. */
    private static final Instant NOW = Instant.parse("2026-10-10T12:00:00Z");

    @Mock
    private OutboxEventRepository outboxEvents;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private DataSource dataSource;

    @Mock
    private Connection connection;

    @Mock
    private DatabaseMetaData metaData;

    @Mock
    private PreparedStatement preparedStatement;

    @Mock
    private ResultSet resultSet;

    @Mock
    private MeterRegistry meterRegistry;

    @Mock
    private Counter counter;

    /** Fixed time source for test assertions. */
    private Clock clock;

    /** Service instance under test. */
    private OutboxPurgeService purgeService;

    /**
     * Initializes test fixtures and sets up mocked transactions and default settings.
     */
    @BeforeEach
    void setUp() {
        clock = Clock.fixed(NOW, ZoneOffset.UTC);
        TransactionStatus status = mock(TransactionStatus.class);
        lenient().when(transactionManager.getTransaction(any())).thenReturn(status);

        // Configure default test settings with small batch size (2) for easy pagination verification
        OutboxPurgeSettings settings = new OutboxPurgeSettings(14, 2, 50);
        purgeService = new OutboxPurgeService(
                outboxEvents, clock, transactionManager, dataSource, meterRegistry, settings);
    }

    /**
     * Mocks a PostgreSQL JDBC connection and the result of the pg_try_advisory_lock query.
     *
     * @param acquired whether the advisory lock should report success
     * @throws SQLException on database mock errors
     */
    private void mockPostgresLock(boolean acquired) throws SQLException {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(connection.prepareStatement(anyString())).thenReturn(preparedStatement);
        when(preparedStatement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getBoolean(1)).thenReturn(acquired);
    }

    /**
     * Verifies that when the number of candidates is less than batch size,
     * exactly one batch is executed and the loop terminates immediately.
     */
    @Test
    @DisplayName("Deletes single batch and terminates when candidate count is less than batch size")
    void purgeDeletesSingleBatchWhenResultsLessThanBatchSize() throws Exception {
        mockPostgresLock(true);
        when(meterRegistry.counter("outbox.purge.deleted.events")).thenReturn(counter);

        UUID id1 = UUID.randomUUID();
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(id1));
        when(outboxEvents.deleteTerminalEventsByIds(List.of(id1), TERMINAL)).thenReturn(1);

        OutboxPurgeResponse response = purgeService.purge(null, null);

        // Assert 1 record deleted in 1 batch
        assertThat(response.deletedCount()).isEqualTo(1);
        assertThat(response.batchesProcessed()).isEqualTo(1);
        verify(outboxEvents, times(1)).deleteTerminalEventsByIds(List.of(id1), TERMINAL);
        verify(counter).increment(1);
        verify(connection).close();
    }

    /**
     * Verifies that the purge loop iteratively processes multiple batches until
     * no further records are found.
     */
    @Test
    @DisplayName("Iteratively deletes multiple batches until candidate results are exhausted")
    void purgeDeletesMultipleBatchesUntilEmpty() throws Exception {
        mockPostgresLock(true);
        when(meterRegistry.counter("outbox.purge.deleted.events")).thenReturn(counter);

        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        UUID id3 = UUID.randomUUID();

        // Batch 1 returns 2 records, Batch 2 returns 1 record (< batch size 2, terminating loop)
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(id1, id2))
                .thenReturn(List.of(id3));
        when(outboxEvents.deleteTerminalEventsByIds(List.of(id1, id2), TERMINAL)).thenReturn(2);
        when(outboxEvents.deleteTerminalEventsByIds(List.of(id3), TERMINAL)).thenReturn(1);

        OutboxPurgeResponse response = purgeService.purge(null, null);

        // Total 3 deleted across 2 batches
        assertThat(response.deletedCount()).isEqualTo(3);
        assertThat(response.batchesProcessed()).isEqualTo(2);
        verify(outboxEvents).deleteTerminalEventsByIds(List.of(id1, id2), TERMINAL);
        verify(outboxEvents).deleteTerminalEventsByIds(List.of(id3), TERMINAL);
        verify(counter).increment(3);
        verify(connection).close();
    }

    /**
     * Verifies that the purge loop halts once the configured max batches limit is reached,
     * even if more candidates remain in the database.
     */
    @Test
    @DisplayName("Halts execution once configured max batches limit is reached")
    void purgeStopsAtConfiguredMaxBatches() throws Exception {
        // Instantiate a dedicated service with maxBatches = 2
        OutboxPurgeSettings settings = new OutboxPurgeSettings(14, 2, 2);
        OutboxPurgeService serviceWithMaxBatches = new OutboxPurgeService(
                outboxEvents, clock, transactionManager, dataSource, meterRegistry, settings);
        mockPostgresLock(true);
        when(meterRegistry.counter("outbox.purge.deleted.events")).thenReturn(counter);

        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();

        // Database continues returning full batches of 2 records
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(id1, id2));
        when(outboxEvents.deleteTerminalEventsByIds(List.of(id1, id2), TERMINAL)).thenReturn(2);

        OutboxPurgeResponse response = serviceWithMaxBatches.purge(null, null);

        // Exactly 2 batches processed, 4 total records deleted
        assertThat(response.deletedCount()).isEqualTo(4);
        assertThat(response.batchesProcessed()).isEqualTo(2);
        verify(outboxEvents, times(2)).deleteTerminalEventsByIds(List.of(id1, id2), TERMINAL);
        verify(connection).close();
    }

    /**
     * Verifies that when an individual chunk transaction fails with an exception,
     * the error is logged and the loop halts cleanly, preserving previously committed chunks.
     */
    @Test
    @DisplayName("Tolerates chunk failure gracefully and preserves previously committed progress")
    void purgeToleratesChunkFailureAndPreservesPriorProgress() throws Exception {
        mockPostgresLock(true);
        when(meterRegistry.counter("outbox.purge.deleted.events")).thenReturn(counter);

        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        UUID id3 = UUID.randomUUID();

        // Batch 1 succeeds, Batch 2 throws an exception
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(id1, id2))
                .thenReturn(List.of(id3));
        when(outboxEvents.deleteTerminalEventsByIds(List.of(id1, id2), TERMINAL)).thenReturn(2);
        when(outboxEvents.deleteTerminalEventsByIds(List.of(id3), TERMINAL))
                .thenThrow(new RuntimeException("Simulated database chunk error"));

        OutboxPurgeResponse response = purgeService.purge(null, null);

        // Progress from batch 1 is preserved and reported
        assertThat(response.deletedCount()).isEqualTo(2);
        assertThat(response.batchesProcessed()).isEqualTo(1);
        verify(counter).increment(2);
        verify(connection).close();
    }

    /**
     * Verifies that when the PostgreSQL advisory lock is held by another instance,
     * execution is skipped immediately without querying or deleting records.
     */
    @Test
    @DisplayName("Skips execution when advisory lock is held by another replica")
    void purgeSkipsExecutionWhenAdvisoryLockNotAcquired() throws Exception {
        mockPostgresLock(false);

        OutboxPurgeResponse response = purgeService.purge(null, null);

        // Zero records deleted, zero batches processed
        assertThat(response.deletedCount()).isZero();
        assertThat(response.batchesProcessed()).isZero();
        verify(outboxEvents, never()).findTerminalEventIdsForPurge(any(), anyList(), any(), any());
        verify(outboxEvents, never()).deleteTerminalEventsByIds(anyList(), anyList());
        verify(connection).close();
    }

    /**
     * Verifies that when running against a non-PostgreSQL database, the service proceeds safely
     * without attempting PostgreSQL-specific advisory lock queries.
     */
    @Test
    @DisplayName("Proceeds without advisory lock when database is not PostgreSQL (e.g., H2)")
    void purgeProceedsWhenDatabaseIsNotPostgres() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn("H2");

        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        OutboxPurgeResponse response = purgeService.purge(7, null);

        assertThat(response.deletedCount()).isZero();
        verify(connection).close();
    }

    /**
     * Verifies that when no eligible terminal outbox records are present,
     * zero deletions are reported and the calculated cutoff timestamp is accurate.
     */
    @Test
    @DisplayName("Handles empty candidate list cleanly and reports accurate cutoff timestamp")
    void purgeHandlesNoEligibleRecords() throws Exception {
        mockPostgresLock(true);
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        OutboxPurgeResponse response = purgeService.purge(7, null);

        assertThat(response.deletedCount()).isZero();
        assertThat(response.batchesProcessed()).isZero();
        assertThat(response.cutoffTimestamp()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC).minusDays(7));
        verify(outboxEvents, never()).deleteTerminalEventsByIds(anyList(), anyList());
        verify(connection).close();
    }

    /**
     * Verifies that the purge service operates properly when no DataSource is injected.
     */
    @Test
    @DisplayName("Operates properly when DataSource is null (unlocked fallback)")
    void purgeOperatesWithoutDataSource() {
        OutboxPurgeSettings settings = new OutboxPurgeSettings(14, 2, 50);
        OutboxPurgeService serviceWithoutDs = new OutboxPurgeService(
                outboxEvents, clock, transactionManager, null, meterRegistry, settings);

        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        OutboxPurgeResponse response = serviceWithoutDs.purge(null, null);

        assertThat(response.deletedCount()).isZero();
    }

    /**
     * Verifies that a purge whose lock connection cannot even be opened logs a warning
     * and continues unlocked instead of aborting the maintenance run.
     */
    @Test
    @DisplayName("Proceeds unlocked when the lock connection cannot be opened")
    void purgeProceedsUnlockedWhenTheLockConnectionCannotBeOpened() throws Exception {
        when(dataSource.getConnection()).thenThrow(new SQLException("pool exhausted"));
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        OutboxPurgeResponse response = purgeService.purge(null, null);

        assertThat(response.deletedCount()).isZero();
        verify(outboxEvents).findTerminalEventIdsForPurge(
                any(), anyList(), any(LocalDateTime.class), any(Pageable.class));
    }

    /**
     * Verifies that unreadable connection metadata means "not PostgreSQL", so the purge
     * keeps going without ever attempting an advisory lock query.
     */
    @Test
    @DisplayName("Proceeds without a lock when the connection metadata cannot be read")
    void purgeProceedsWithoutALockWhenMetadataCannotBeRead() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenThrow(new SQLException("metadata unavailable"));
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        OutboxPurgeResponse response = purgeService.purge(null, null);

        assertThat(response.deletedCount()).isZero();
        verify(connection).close();
        verify(connection, never()).prepareStatement(anyString());
    }

    /**
     * Verifies that a lock query failing at execution time is treated as "held elsewhere",
     * so the run stops before touching a single outbox row.
     */
    @Test
    @DisplayName("Deletes nothing when the advisory lock query itself fails")
    void purgeDeletesNothingWhenTheAdvisoryLockQueryFails() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(connection.prepareStatement(anyString())).thenThrow(new SQLException("lock query failed"));

        OutboxPurgeResponse response = purgeService.purge(null, null);

        assertThat(response.deletedCount()).isZero();
        assertThat(response.batchesProcessed()).isZero();
        verify(outboxEvents, never()).findTerminalEventIdsForPurge(any(), anyList(), any(), any());
        verify(connection).close();
    }

    /**
     * Verifies that an unlock failure discards the pooled connection instead of leaving a
     * session advisory lock behind for every later purge, and survives a failing abort too.
     */
    @Test
    @DisplayName("Discards the connection when the advisory lock cannot be released")
    void purgeDropsTheConnectionWhenTheLockCannotBeReleased() throws Exception {
        mockPostgresLock(true);
        when(connection.prepareStatement("SELECT pg_advisory_unlock(?)"))
                .thenThrow(new SQLException("unlock failed"));
        doThrow(new SQLException("abort refused")).when(connection).abort(any(Executor.class));
        when(outboxEvents.findTerminalEventIdsForPurge(any(), anyList(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        OutboxPurgeResponse response = purgeService.purge(null, null);

        assertThat(response.deletedCount()).isZero();
        verify(connection).abort(any(Executor.class));
        verify(connection).close();
    }
}
