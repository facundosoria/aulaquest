package ar.edu.utn.frc.tup.p4.outbox.service;

import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Service orchestrating chunked, transactional, and safe deletion of terminal outbox events.
 *
 * <p>Operational characteristics and safeguards:
 * <ul>
 *   <li><b>Chunked Transactions:</b> Rather than executing a monolithic bulk DELETE that holds long-lived
 *       locks and saturates the PostgreSQL Write-Ahead Log (WAL), deletion is performed in discrete,
 *       short transactions defined by {@link OutboxPurgeSettings#batchSize()}.</li>
 *   <li><b>Multi-Replica Mutual Exclusion:</b> Uses PostgreSQL session-level advisory locks
 *       ({@code pg_try_advisory_lock}) on a dedicated JDBC connection to ensure only a single instance
 *       executes the purge workflow at any given time in multi-replica deployments.</li>
 *   <li><b>Fallback Without Advisory Lock:</b> If acquiring the dedicated database connection fails
 *       (e.g., non-PostgreSQL environment, temporary pool exhaustion), the purge safely proceeds unlocked.
 *       Because every chunk delete query atomically verifies with {@code NOT EXISTS} clauses that no
 *       Accounting outcome references the event, execution remains strictly idempotent and safe, though
 *       concurrent runs may scan redundant chunks.</li>
 *   <li><b>TOCTOU Resilience:</b> Addresses Time-of-Check to Time-of-Use race conditions where an Accounting
 *       confirmation or rejection is registered concurrently after ID selection. The delete query
 *       atomically re-evaluates {@code NOT EXISTS} conditions during deletion, avoiding foreign key
 *       constraint violations.</li>
 *   <li><b>Chunk Error Tolerance:</b> If an individual chunk transaction encounters an unexpected database
 *       exception, the service catches the failure, logs a warning, and stops the current run gracefully.
 *       Previously committed chunks remain preserved, and the database is not repeatedly hammered.</li>
 *   <li><b>Administrative On-Demand Purge:</b> Authorized administrators can trigger immediate maintenance
 *       cycles via the administrative REST endpoint, optionally overriding retention thresholds or
 *       setting retention days to 0 for a complete terminal cleanup.</li>
 * </ul>
 *
 * @see OutboxPurgeSettings
 * @see OutboxEventRepository
 * @see OutboxPurgeResponse
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class OutboxPurgeService {

    /** Logger for purge execution lifecycle and operational observability. */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxPurgeService.class);

    /**
     * PostgreSQL advisory lock numeric identifier for outbox purge mutual exclusion.
     * Chosen as an arbitrary constant within the signed 64-bit integer range.
     */
    private static final long ADVISORY_LOCK_ID = 5432101L;

    /**
     * Terminal publication statuses eligible for pruning once past the retention threshold.
     * Only events that reached a definitive final state (PUBLISHED or CANCELLED) are considered.
     */
    private static final List<OutboxEventStatus> TERMINAL_STATUSES = List.of(
            OutboxEventStatus.PUBLISHED,
            OutboxEventStatus.CANCELLED
    );

    /** Repository for persisted outbox events. */
    private final OutboxEventRepository outboxEvents;

    /** Application time source for deterministic timestamp calculations. */
    private final Clock clock;

    /** Transaction template executing chunked delete operations in isolated transactions. */
    private final TransactionTemplate transactions;

    /** Optional data source for acquiring dedicated PostgreSQL advisory lock connections. */
    private final DataSource dataSource;

    /** Optional Micrometer telemetry registry for tracking deletion counters. */
    private final MeterRegistry meters;

    /** Configured operational purge thresholds, batch sizes, and max cycle limits. */
    private final OutboxPurgeSettings settings;

    /**
     * Creates the outbox purge service with explicit dependencies.
     *
     * @param repository outbox persistence repository
     * @param timeSource application time source
     * @param transactionManager transaction manager used for chunked execution
     * @param ds optional data source for acquiring advisory locking connections
     * @param registry optional metrics registry for recording deleted event counts
     * @param purgeSettings optional configured purge settings; falls back to defaults if null
     */
    public OutboxPurgeService(
            OutboxEventRepository repository,
            Clock timeSource,
            PlatformTransactionManager transactionManager,
            @Nullable DataSource ds,
            @Nullable MeterRegistry registry,
            @Nullable OutboxPurgeSettings purgeSettings) {
        outboxEvents = repository;
        clock = timeSource;
        transactions = new TransactionTemplate(transactionManager);
        dataSource = ds;
        meters = registry;
        settings = purgeSettings != null ? purgeSettings : OutboxPurgeSettings.DEFAULT;
    }

    /**
     * Executes the outbox purge workflow in discrete batches.
     *
     * <p>Execution algorithm:
     * <ol>
     *   <li>Determine effective retention days and maximum batch limit from parameters or settings.</li>
     *   <li>Calculate cutoff timestamp based on the application clock.</li>
     *   <li>Attempt to acquire a PostgreSQL session-level advisory lock if a DataSource is available.</li>
     *   <li>If locked by another replica, skip execution immediately and return zero deleted records.</li>
     *   <li>Execute chunked deletion loop until eligible events are exhausted or max batches is reached.</li>
     *   <li>Release the advisory lock in a finally block to ensure connection cleanup.</li>
     *   <li>Record Micrometer metrics and emit operational summary logs.</li>
     * </ol>
     *
     * <p>Setting retention days to 0 is explicitly permitted for authorized administrators to purge
     * all historical terminal events immediately on demand.
     *
     * @param requestedRetentionDays optional override for retention period in days (>= 0);
     *                               if null or invalid, the configured default is applied
     * @param requestedMaxBatches optional override for maximum chunks executed in this cycle (> 0);
     *                            if null or invalid, the configured default is applied
     * @return purge summary detailing total deleted rows, batches processed, cutoff timestamp, and duration
     */
    public OutboxPurgeResponse purge(
            @Nullable Integer requestedRetentionDays,
            @Nullable Integer requestedMaxBatches) {
        return purge(requestedRetentionDays, requestedMaxBatches, null);
    }

    /**
     * Same purge limited to one organization: the administrative endpoint never deletes
     * another organization's rows. The scheduled job passes null and covers them all.
     *
     * @param requestedRetentionDays optional override for retention period in days (>= 0)
     * @param requestedMaxBatches optional override for maximum chunks executed (> 0)
     * @param organizationId organization whose events are purged, or null for all of them
     * @return purge summary
     */
    public OutboxPurgeResponse purge(
            @Nullable Integer requestedRetentionDays,
            @Nullable Integer requestedMaxBatches,
            @Nullable UUID organizationId) {
        // Resolve effective retention days (supports 0 for administrative full cleanup)
        int retentionDays = (requestedRetentionDays != null && requestedRetentionDays >= 0)
                ? requestedRetentionDays : settings.retentionDays();

        // Resolve effective maximum batch iterations
        int maxBatches = (requestedMaxBatches != null && requestedMaxBatches > 0)
                ? requestedMaxBatches : settings.maxBatches();

        // Calculate the deletion cutoff timestamp based on the injected clock
        LocalDateTime cutoff = LocalDateTime.now(clock).minusDays(retentionDays);
        long startMs = clock.millis();

        // Coordinate execution across replicas using PostgreSQL advisory locking
        if (dataSource != null) {
            try (Connection lockConn = dataSource.getConnection()) {
                if (isPostgreSql(lockConn)) {
                    // Try to acquire non-blocking session-level advisory lock
                    if (!tryAcquireAdvisoryLock(lockConn)) {
                        LOGGER.info("OUTBOX_PURGE_SKIPPED_LOCKED_BY_ANOTHER_INSTANCE cutoff={}", cutoff);
                        return new OutboxPurgeResponse(0, 0, cutoff, clock.millis() - startMs);
                    }
                    try {
                        // Execute chunked deletion under active advisory lock
                        return executeBatchedPurge(organizationId, cutoff, maxBatches, startMs);
                    } finally {
                        // Always release advisory lock cleanly upon completion or exception
                        releaseAdvisoryLock(lockConn);
                    }
                }
            } catch (SQLException ex) {
                // If advisory locking fails (e.g. pool exhaustion), proceed unlocked safely
                LOGGER.warn("PostgreSQL advisory lock unavailable (proceeding unlocked): {}", ex.getMessage());
            }
        }

        // Execute purge directly for non-PostgreSQL environments or when lock connection failed
        return executeBatchedPurge(organizationId, cutoff, maxBatches, startMs);
    }

    /**
     * Iteratively executes deletion chunks within isolated transactions.
     *
     * <p>In each iteration:
     * <ul>
     *   <li>Queries candidate terminal event identifiers matching status and cutoff timestamp.</li>
     *   <li>Executes an isolated delete transaction with {@code NOT EXISTS} checks against Accounting tables.</li>
     *   <li>If an individual chunk fails with an exception, logs a warning and exits the loop without
     *       rolling back previous committed chunks.</li>
     *   <li>Terminates early when candidate list is empty or fewer rows than batchSize were deleted.</li>
     * </ul>
     *
     * @param organizationId organization whose events are purged, or null for all of them
     * @param cutoff cutoff timestamp before which terminal events may be pruned
     * @param maxBatches maximum transaction chunks allowed in this execution
     * @param startMs start timestamp in milliseconds for duration calculation
     * @return purge execution summary
     */
    private OutboxPurgeResponse executeBatchedPurge(
            UUID organizationId, LocalDateTime cutoff, int maxBatches, long startMs) {
        int totalDeleted = 0;
        int batchesProcessed = 0;
        Pageable pageable = PageRequest.of(0, settings.batchSize());

        // Process up to the configured or requested maximum batch limit
        while (batchesProcessed < maxBatches) {
            // Find batch of terminal event IDs eligible for purging (excluding referenced outcomes)
            List<UUID> candidateIds = outboxEvents.findTerminalEventIdsForPurge(
                    organizationId, TERMINAL_STATUSES, cutoff, pageable);

            // Exit loop if no eligible candidate events remain
            if (candidateIds == null || candidateIds.isEmpty()) {
                break;
            }

            int deletedCount;
            try {
                // Execute chunk deletion in its own small, committed transaction
                Integer deletedInChunk = transactions.execute(status ->
                        outboxEvents.deleteTerminalEventsByIds(candidateIds, TERMINAL_STATUSES));
                deletedCount = Objects.requireNonNullElse(deletedInChunk, 0);
            } catch (Exception ex) {
                // On unexpected chunk error, stop run gracefully preserving prior committed work
                LOGGER.warn("OUTBOX_PURGE_CHUNK_FAILED error={}", ex.getMessage());
                break;
            }

            totalDeleted += deletedCount;
            batchesProcessed++;

            // If deleted count was strictly less than batch size, no more full pages exist
            if (deletedCount < settings.batchSize()) {
                break;
            }
        }

        long durationMs = clock.millis() - startMs;

        // Log execution summary and increment Micrometer metrics if rows were deleted
        if (totalDeleted > 0) {
            LOGGER.info("OUTBOX_TERMINAL_EVENTS_PURGED count={} batches={} cutoff={} durationMs={}",
                    totalDeleted, batchesProcessed, cutoff, durationMs);
            if (meters != null) {
                meters.counter("outbox.purge.deleted.events").increment(totalDeleted);
            }
        }

        return new OutboxPurgeResponse(totalDeleted, batchesProcessed, cutoff, durationMs);
    }

    /**
     * Determines whether the given JDBC connection points to a PostgreSQL database.
     *
     * @param connection database connection to inspect
     * @return {@code true} if product name contains 'postgres' (case-insensitive); {@code false} otherwise
     */
    private boolean isPostgreSql(Connection connection) {
        try {
            DatabaseMetaData meta = connection.getMetaData();
            return meta != null && meta.getDatabaseProductName() != null
                    && meta.getDatabaseProductName().toLowerCase(Locale.ROOT).contains("postgres");
        } catch (SQLException ex) {
            return false;
        }
    }

    /**
     * Attempts to acquire a PostgreSQL session-level advisory lock non-blockingly.
     *
     * @param connection dedicated PostgreSQL JDBC connection
     * @return {@code true} if the lock was successfully acquired; {@code false} if held by another session
     */
    private boolean tryAcquireAdvisoryLock(Connection connection) {
        try (PreparedStatement stmt = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
            stmt.setLong(1, ADVISORY_LOCK_ID);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        } catch (SQLException ex) {
            LOGGER.warn("PostgreSQL advisory lock query failed: {}", ex.getMessage());
            return false;
        }
    }

    /**
     * Releases the PostgreSQL session-level advisory lock previously acquired on the connection.
     *
     * @param connection dedicated PostgreSQL JDBC connection holding the advisory lock
     */
    private void releaseAdvisoryLock(Connection connection) {
        try (PreparedStatement stmt = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
            stmt.setLong(1, ADVISORY_LOCK_ID);
            stmt.executeQuery();
        } catch (SQLException ex) {
            // A session lock left on a pooled connection would block every future purge; drop the session.
            LOGGER.warn("PostgreSQL advisory unlock failed, discarding connection: {}", ex.getMessage());
            try {
                connection.abort(Runnable::run);
            } catch (SQLException abortEx) {
                LOGGER.warn("Could not abort connection after failed advisory unlock: {}", abortEx.getMessage());
            }
        }
    }
}
