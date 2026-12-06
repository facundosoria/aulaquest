package ar.edu.utn.frc.tup.p4.community.integration.kafka.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes the outbox rows that were published longer ago than the retention. Nothing else ever
 * removes them, so without this job {@code outbox_events} grows for as long as the service runs.
 * Pending rows are never touched. Each run deletes at most one batch, so the transaction stays
 * short and the table is never locked for long; {@code SKIP LOCKED} keeps several replicas from
 * waiting on each other.
 */
@Component
@ConditionalOnProperty(name = "app.outbox.purge.enabled", havingValue = "true", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class OutboxPurgeJob {

    /** Logger of the job. */
    private static final Logger LOG = LoggerFactory.getLogger(OutboxPurgeJob.class);

    /** Template used to delete from the outbox table. */
    private final JdbcTemplate jdbcTemplate;

    /** Clock used to compute the retention cutoff. */
    private final Clock clock;

    /** How long a published row is kept. */
    private final Duration retention;

    /** Maximum number of rows deleted per run. */
    private final int batchSize;

    /**
     * Constructs the job with the system clock.
     *
     * @param pJdbcTemplate template used to delete from the outbox table
     * @param pRetention how long a published row is kept
     * @param pBatchSize maximum number of rows deleted per run
     */
    @Autowired
    public OutboxPurgeJob(final JdbcTemplate pJdbcTemplate,
                          @Value("${app.outbox.purge.retention:7d}") final Duration pRetention,
                          @Value("${app.outbox.purge.batch-size:1000}") final int pBatchSize) {
        this(pJdbcTemplate, Clock.systemUTC(), pRetention, pBatchSize);
    }

    /**
     * Constructor with an explicit clock, for tests.
     *
     * @param pJdbcTemplate template used to delete from the outbox table
     * @param pClock clock
     * @param pRetention how long a published row is kept
     * @param pBatchSize maximum number of rows deleted per run
     */
    public OutboxPurgeJob(final JdbcTemplate pJdbcTemplate, final Clock pClock, final Duration pRetention,
                          final int pBatchSize) {
        this.jdbcTemplate = pJdbcTemplate;
        this.clock = pClock;
        this.retention = pRetention;
        this.batchSize = pBatchSize;
    }

    /**
     * Deletes one batch of rows published before the retention cutoff.
     */
    @Scheduled(fixedDelayString = "${app.outbox.purge.fixed-delay:600000}")
    @Transactional
    public void purgePublished() {
        final OffsetDateTime cutoff = OffsetDateTime.now(clock).minus(retention);
        final int deleted = jdbcTemplate.update(
                "DELETE FROM outbox_events WHERE id IN ("
                        + "SELECT id FROM outbox_events WHERE published_at IS NOT NULL AND published_at < ? "
                        + "ORDER BY published_at LIMIT ? FOR UPDATE SKIP LOCKED)",
                cutoff,
                batchSize);
        if (deleted > 0) {
            LOG.info("Purged {} outbox events published before {}", deleted, cutoff);
        }
    }
}
