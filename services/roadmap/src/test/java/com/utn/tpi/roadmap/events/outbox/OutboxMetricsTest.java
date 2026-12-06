package com.utn.tpi.roadmap.events.outbox;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises global metric SQL against a real database, including empty and deleted rows. */
class OutboxMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private JdbcTemplate jdbc;

    private OutboxMetrics metrics;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:outbox-metrics-" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE TABLE outbox_event (status VARCHAR(16), created_at TIMESTAMP WITH TIME ZONE, "
                + "locked_until TIMESTAMP WITH TIME ZONE, deleted_at TIMESTAMP WITH TIME ZONE)");
        metrics = new OutboxMetrics(jdbc, registry);
    }

    @Test
    void refreshPublishesOnlyLiveRowsAndCountsExpiredAndUnclaimedLocks() {
        insert("PENDING", Instant.now().minusSeconds(90), null, null);
        insert("PROCESSING", Instant.now(), Instant.now().minusSeconds(1), null);
        insert("PROCESSING", Instant.now(), null, null);
        insert("PROCESSING", Instant.now(), Instant.now().plusSeconds(60), null);
        insert("FAILED", Instant.now(), null, null);
        insert("PUBLISHED", Instant.now(), null, null);
        for (String status : new String[]{"PENDING", "PROCESSING", "FAILED"}) {
            insert(status, Instant.now().minusSeconds(900), null, Instant.now());
        }

        metrics.refresh();

        assertThat(registry.get(OutboxMetrics.PENDING_GAUGE).gauge().value()).isEqualTo(1.0d);
        assertThat(registry.get(OutboxMetrics.PROCESSING_GAUGE).gauge().value()).isEqualTo(3.0d);
        assertThat(registry.get(OutboxMetrics.EXPIRED_PROCESSING_GAUGE).gauge().value()).isEqualTo(2.0d);
        assertThat(registry.get(OutboxMetrics.FAILED_GAUGE).gauge().value()).isEqualTo(1.0d);
        assertThat(registry.get(OutboxMetrics.OLDEST_PENDING_AGE_GAUGE).gauge().value()).isBetween(89.0d, 120.0d);
    }

    @Test
    void emptyOutboxHasZeroCountsAndAge() {
        assertThat(metrics.capture()).isEqualTo(new OutboxMetrics.OutboxSnapshot(0, 0, 0, 0, Duration.ZERO));
    }

    @Test
    void captureClampsFutureTimestampsToZeroAge() {
        insert("PENDING", Instant.now().plus(Duration.ofMinutes(1)), null, null);

        assertThat(metrics.capture()).isEqualTo(new OutboxMetrics.OutboxSnapshot(1, 0, 0, 0, Duration.ZERO));
    }

    @Test
    void dltCountersCountPublicationsAndFailures() {
        metrics.recordDltPublished();
        metrics.recordDltPublished();
        metrics.recordDltFailure();

        assertThat(registry.get(OutboxMetrics.DLT_PUBLISHED_COUNTER).counter().count()).isEqualTo(2.0d);
        assertThat(registry.get(OutboxMetrics.DLT_FAILED_COUNTER).counter().count()).isEqualTo(1.0d);
    }

    private void insert(String status, Instant createdAt, Instant lockedUntil, Instant deletedAt) {
        jdbc.update("INSERT INTO outbox_event (status, created_at, locked_until, deleted_at) VALUES (?, ?, ?, ?)",
                status, Timestamp.from(createdAt), lockedUntil == null ? null : Timestamp.from(lockedUntil),
                deletedAt == null ? null : Timestamp.from(deletedAt));
    }
}
