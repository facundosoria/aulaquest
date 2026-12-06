package ar.edu.utn.frc.tup.p4.outbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * Isolated unit test suite for multi-replica concurrency, advisory locking,
 * chunk tolerance, and telemetry in {@link OutboxPurgeService}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class OutboxPurgeAndMaintenanceResilienceTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-27T10:00:00Z");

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
    private PreparedStatement statement;

    @Mock
    private ResultSet resultSet;

    @Mock
    private MeterRegistry meterRegistry;

    @Mock
    private Counter counter;

    private Clock fixedClock;
    private OutboxPurgeSettings settings;
    private OutboxPurgeService service;

    @BeforeEach
    void setUp() throws SQLException {
        fixedClock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        settings = new OutboxPurgeSettings(7, 50, 10);

        when(meterRegistry.counter("outbox.purge.deleted.events")).thenReturn(counter);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(connection.prepareStatement(any())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);

        // Transaction status stub for chunk runner
        TransactionStatus status = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(status);

        service = new OutboxPurgeService(
                outboxEvents, fixedClock, transactionManager, dataSource, meterRegistry, settings);
    }

    @Test
    @DisplayName("purge skips execution when another replica holds PostgreSQL advisory lock")
    void purgeSkipsWhenAdvisoryLockHeldByAnotherInstance() throws SQLException {
        // Advisory lock query returns false (already held)
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getBoolean(1)).thenReturn(false);

        OutboxPurgeResponse response = service.purge(7, 10);

        assertThat(response).isNotNull();
        assertThat(response.deletedCount()).isEqualTo(0);
        assertThat(response.batchesProcessed()).isEqualTo(0);
        verify(outboxEvents, never()).findTerminalEventIdsForPurge(any(), any(), any(), any());
    }

    @Test
    @DisplayName("purge proceeds unlocked when dataSource throws SQLException")
    void purgeProceedsUnlockedWhenDataSourceFails() throws SQLException {
        when(dataSource.getConnection()).thenThrow(new SQLException("Pool connection timeout"));

        when(outboxEvents.findTerminalEventIdsForPurge(any(), any(), any(), any()))
                .thenReturn(List.of());

        OutboxPurgeResponse response = service.purge(7, 10);

        assertThat(response).isNotNull();
        assertThat(response.deletedCount()).isEqualTo(0);
        verify(outboxEvents).findTerminalEventIdsForPurge(any(), any(), any(), any());
    }

    @Test
    @DisplayName("purge executes chunked deletion and updates Micrometer metrics")
    void purgeExecutesChunkedDeletionSuccessfully() throws SQLException {
        // Advisory lock acquired
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getBoolean(1)).thenReturn(true);

        UUID eventId1 = UUID.randomUUID();
        UUID eventId2 = UUID.randomUUID();
        when(outboxEvents.findTerminalEventIdsForPurge(any(), any(), any(), any()))
                .thenReturn(List.of(eventId1, eventId2))
                .thenReturn(List.of());

        // Returns count equal to 2 (less than batchSize 50, so loop finishes after 1 batch)
        when(outboxEvents.deleteTerminalEventsByIds(any(), any())).thenReturn(2);

        OutboxPurgeResponse response = service.purge(0, 5);

        assertThat(response).isNotNull();
        assertThat(response.deletedCount()).isEqualTo(2);
        assertThat(response.batchesProcessed()).isEqualTo(1);
        verify(counter).increment(2);
    }

    @Test
    @DisplayName("purge stops gracefully without rolling back prior work when chunk fails")
    void purgeStopsGracefullyOnChunkException() throws SQLException {
        // Unlocked execution (dataSource null)
        OutboxPurgeService unlockedService = new OutboxPurgeService(
                outboxEvents, fixedClock, transactionManager, null, null, settings);

        UUID eventId1 = UUID.randomUUID();
        when(outboxEvents.findTerminalEventIdsForPurge(any(), any(), any(), any()))
                .thenReturn(List.of(eventId1));

        when(outboxEvents.deleteTerminalEventsByIds(any(), any()))
                .thenThrow(new RuntimeException("Deadlock detected during batch deletion"));

        OutboxPurgeResponse response = unlockedService.purge(null, null);

        assertThat(response).isNotNull();
        assertThat(response.deletedCount()).isEqualTo(0);
        assertThat(response.batchesProcessed()).isEqualTo(0);
    }
}
