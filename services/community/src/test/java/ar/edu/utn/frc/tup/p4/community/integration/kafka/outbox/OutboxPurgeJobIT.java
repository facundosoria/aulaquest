package ar.edu.utn.frc.tup.p4.community.integration.kafka.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration tests of {@link OutboxPurgeJob} against a real PostgreSQL 16 container. The job
 * bean is disabled in the {@code test} profile, so the IT builds it over the real
 * {@link org.springframework.jdbc.core.JdbcTemplate} and drives it explicitly.
 */
class OutboxPurgeJobIT extends AbstractIntegrationTest {

    private static final Duration RETENTION = Duration.ofDays(7);

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("Borra solo los publicados mas viejos que la retencion y deja pendientes y recientes")
    void deletesOnlyPublishedEventsOlderThanTheRetention() {
        final UUID oldPublished = seed(daysAgo(30), daysAgo(20));
        final UUID recentPublished = seed(daysAgo(30), daysAgo(1));
        final UUID oldPending = seed(daysAgo(30), null);

        purge(100);

        assertThat(exists(oldPublished)).isFalse();
        assertThat(exists(recentPublished)).isTrue();
        assertThat(exists(oldPending)).isTrue();
    }

    @Test
    @DisplayName("Respeta el tamano del lote y avanza en corridas sucesivas")
    void deletesAtMostOneBatchPerRun() {
        for (int i = 0; i < 5; i++) {
            seed(daysAgo(30), daysAgo(20 - i));
        }

        purge(2);
        assertThat(count()).isEqualTo(3);

        purge(2);
        purge(2);
        assertThat(count()).isZero();
    }

    private void purge(final int batchSize) {
        final OutboxPurgeJob job = new OutboxPurgeJob(jdbc, Clock.systemUTC(), RETENTION, batchSize);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> job.purgePublished());
    }

    private UUID seed(final OffsetDateTime createdAt, final OffsetDateTime publishedAt) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO outbox_events "
                        + "(id, topic, message_key, event_type, payload, created_at, published_at, organization_id) "
                        + "VALUES (?, 'courses.events', 'key', 'COURSE_CREATED', ?::jsonb, ?, ?, ?)",
                id, "{\"event_id\":\"" + id + "\"}", createdAt, publishedAt, TestOrganizations.ORGANIZATION_ID);
        return id;
    }

    private boolean exists(final UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM outbox_events WHERE id = ?)", Boolean.class, id));
    }

    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
    }

    private OffsetDateTime daysAgo(final long days) {
        return OffsetDateTime.now(ZoneOffset.UTC).minusDays(days);
    }
}
